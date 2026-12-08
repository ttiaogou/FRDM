package com.freedom.observation.storage

import com.freedom.observation.api.ObservationExitState
import com.freedom.observation.api.ObservationRecovery
import com.freedom.observation.event.ObservationCodec
import com.freedom.observation.event.ObservationEvent
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import java.util.ArrayDeque

/** One private, bounded JSONL store used only by the observation writer thread. */
internal class ObservationStore(private val rootPath: File) {
    data class Restored(val events: List<ObservationEvent>, val recovery: List<ObservationRecovery>)
    data class SnapshotFile(val sessionId: String, val input: FileInputStream, val byteLimit: Long, val sealed: Boolean) : java.io.Closeable {
        override fun close() = input.close()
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
    private var normalBytes = 0L
    private var importantBytes = 0L
    private var writable = true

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
        return Restored(events.map { it.first }, recovery)
    }

    @Synchronized fun append(event: ObservationEvent, normal: Boolean): AppendResult {
        val directory = current ?: return AppendResult.Failed
        if (!writable) return AppendResult.Failed
        var rolled = 0
        return try {
            val file = checkedFile(directory, File(directory, EVENTS))
            val line = ObservationCodec.encode(event) + "\n"
            val bytes = line.toByteArray(StandardCharsets.UTF_8)
            val budget = if (normal) NORMAL_BUDGET else IMPORTANT_BUDGET
            val used = if (normal) normalBytes else importantBytes
            if (used + bytes.size > budget) {
                if (!normal) return AppendResult.BudgetReached
                rolled = rollOldNormalEvents(directory, file, bytes.size) ?: return AppendResult.BudgetReached
                if (normalBytes + bytes.size > NORMAL_BUDGET) return AppendResult.BudgetReached
            }
            FileOutputStream(file, true).use { output ->
                output.write(bytes)
                output.fd.sync()
            }
            if (normal) normalBytes += bytes.size else importantBytes += bytes.size
            pruneHistory(keepRoomForSession = false)
            if (rolled > 0) AppendResult.Rolled(rolled) else AppendResult.Written
        } catch (_: Exception) {
            writable = false
            if (rolled > 0) AppendResult.FailedAfterRoll(rolled) else AppendResult.Failed
        }
    }

    private fun rollOldNormalEvents(directory: File, file: File, incomingBytes: Int): Int? {
        val needed = (normalBytes + incomingBytes - NORMAL_BUDGET).coerceAtLeast(0)
        if (needed == 0L) return 0
        if (!makeRoomForRoll(file.length())) return null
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
                    if (isNormal(old)) {
                        removedBytes += line.toByteArray(StandardCharsets.UTF_8).size + 1
                        removedEvents++
                        throughSequence = old.sequence
                    }
                }
            }
            if (removedBytes < needed) return null
            var retainedNormal = 0L
            var retainedImportant = 0L
            FileOutputStream(temporary, false).use { output ->
                BufferedReader(InputStreamReader(FileInputStream(file), StandardCharsets.UTF_8)).use { reader ->
                    while (true) {
                        val line = reader.readLine() ?: break
                        val old = ObservationCodec.decode(line)
                        require(old.processSessionId == directory.name)
                        if (isNormal(old) && old.sequence <= throughSequence) continue
                        val encoded = (ObservationCodec.encode(old) + "\n").toByteArray(StandardCharsets.UTF_8)
                        output.write(encoded)
                        if (isNormal(old)) retainedNormal += encoded.size else retainedImportant += encoded.size
                    }
                }
                output.fd.sync()
            }
            if (!temporary.renameTo(file)) { temporary.delete(); return null }
            normalBytes = retainedNormal
            importantBytes = retainedImportant
            return removedEvents
        } catch (_: Exception) {
            temporary.delete()
            return null
        }
    }

    private fun makeRoomForRoll(temporaryBytes: Long): Boolean {
        val directories = sessionDirectories().sortedBy { it.lastModified() }.toMutableList()
        var total = directories.sumOf(::directoryBytes) + temporaryBytes
        while (total > HISTORY_BUDGET) {
            val victim = directories.firstOrNull { it != current } ?: return false
            total -= directoryBytes(victim)
            victim.deleteRecursively()
            directories.remove(victim)
        }
        return true
    }

    private fun isNormal(event: ObservationEvent) = event.level.ordinal < com.freedom.observation.event.ObservationLevel.WARN.ordinal &&
        event.exception == null && event.incident == null

    @Synchronized fun sealSession() {
        val directory = current ?: return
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
                    snapshots += SnapshotFile(directory.name, FileInputStream(checked), byteLimit, File(directory, SEALED).isFile)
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
        val directories = sessionDirectories().sortedBy { it.lastModified() }.toMutableList()
        val allowedCount = if (keepRoomForSession) MAX_SESSIONS - 1 else MAX_SESSIONS
        var total = directories.sumOf(::directoryBytes)
        while (directories.size > allowedCount || total > HISTORY_BUDGET) {
            val victim = directories.firstOrNull { it != current } ?: break
            total -= directoryBytes(victim)
            victim.deleteRecursively()
            directories.remove(victim)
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
        private val SESSION_ID = Regex("[a-f0-9-]{36}")
    }
}
