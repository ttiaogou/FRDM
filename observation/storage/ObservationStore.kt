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
internal class ObservationStore(root: File) {
    data class Restored(val events: List<ObservationEvent>, val recovery: List<ObservationRecovery>)
    data class SnapshotFile(val sessionId: String, val file: File, val byteLimit: Long, val sealed: Boolean)
    enum class AppendResult { WRITTEN, BUDGET_REACHED, FAILED }

    private val root = root.canonicalFile
    private val sessionsRoot = File(this.root, "sessions")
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
            var unreadable: String? = null
            val file = File(directory, EVENTS)
            try {
                if (file.exists()) {
                    BufferedReader(InputStreamReader(FileInputStream(checkedFile(directory, file)), StandardCharsets.UTF_8)).use { reader ->
                        while (true) {
                            val line = reader.readLine() ?: break
                            try {
                                val event = ObservationCodec.decode(line)
                                if (event.processSessionId != directory.name) error("session mismatch")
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
        val directory = current ?: return AppendResult.FAILED
        if (!writable) return AppendResult.FAILED
        return try {
            val file = checkedFile(directory, File(directory, EVENTS))
            val line = ObservationCodec.encode(event) + "\n"
            val bytes = line.toByteArray(StandardCharsets.UTF_8)
            val budget = if (normal) NORMAL_BUDGET else IMPORTANT_BUDGET
            val used = if (normal) normalBytes else importantBytes
            if (used + bytes.size > budget) return AppendResult.BUDGET_REACHED
            FileOutputStream(file, true).use { output ->
                output.write(bytes)
                output.fd.sync()
            }
            if (normal) normalBytes += bytes.size else importantBytes += bytes.size
            pruneHistory(keepRoomForSession = false)
            AppendResult.WRITTEN
        } catch (_: Exception) {
            writable = false
            AppendResult.FAILED
        }
    }

    @Synchronized fun sealSession() {
        val directory = current ?: return
        writeMarker(File(directory, SEALED), "sealed\n")
        File(directory, OPEN).delete()
        current = null
        pruneHistory(keepRoomForSession = false)
    }

    @Synchronized fun snapshotSessions(): List<SnapshotFile> = sessionDirectories()
        .sortedWith(compareBy<File>({ it.lastModified() }, { it.name }))
        .mapNotNull { directory ->
            val file = File(directory, EVENTS)
            if (!file.isFile) null else {
                val checked = checkedFile(directory, file)
                SnapshotFile(directory.name, checked, checked.length(), File(directory, SEALED).isFile)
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
