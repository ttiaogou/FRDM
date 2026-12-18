package com.freedom.runtimelog

import java.io.File
import java.io.IOException
import org.json.JSONObject

internal class LogStorage(internal val directory: File) {
    private val capacity = 100_000_000L
    private val log = File(directory, "runtime.jsonl")
    // Owned exclusively by the existing file writer; not a business state.
    internal val pendingEvidence = HashSet<String>()

    fun append(record: LogRecord) {
        if (!directory.isDirectory && !directory.mkdirs() && !directory.isDirectory) {
            throw IOException("Cannot create runtime log directory")
        }
        log.appendText(record.jsonLine() + "\n", Charsets.UTF_8)
        trim()
    }

    // Only the serial file writer calls storage. A missing folder means its
    // record was removed (or could not be saved); late evidence cannot recreate it.
    fun evidenceFile(relative: String, name: String): File? {
        val folder = File(directory, relative)
        return if (folder.isDirectory) File(folder, name) else null
    }

    fun prepareEvidence(relative: String) {
        val folder = File(directory, relative)
        if (!folder.isDirectory && !folder.mkdirs() && !folder.isDirectory) {
            throw IOException("Cannot create fault evidence directory")
        }
    }

    fun trim() {
        var used = directory.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        if (used <= capacity || !log.isFile) return
        val lines = log.readLines(Charsets.UTF_8)
        val oldest = lines.indices.sortedWith(compareBy<Int> {
            runCatching { JSONObject(lines[it]).getLong("timestamp") }.getOrDefault(Long.MIN_VALUE)
        }.thenBy { it })
        val removed = HashSet<Int>()
        val retired = ArrayList<File>()
        for (index in oldest) {
            if (used <= capacity) break
            val line = lines[index]
            val relative = runCatching { JSONObject(line).optString("evidence") }.getOrDefault("")
            if (relative.startsWith("faults/") && relative.removePrefix("faults/").matches(Regex("[a-f0-9-]{36}"))) {
                val folder = File(directory, relative)
                val bytes = folder.walkTopDown().filter { it.isFile }.sumOf { it.length() }
                retired.add(folder)
                used -= bytes
            }
            removed.add(index)
            used -= line.toByteArray(Charsets.UTF_8).size + 1L
        }
        replaceLines(lines.filterIndexed { index, _ -> index !in removed })
        for (folder in retired) {
            if (!folder.deleteRecursively()) throw IOException("Cannot remove fault evidence")
            pendingEvidence.remove("faults/" + folder.name)
        }
    }

    internal fun replaceLines(lines: List<String>) {
        val temporary = File(directory, "runtime.jsonl.tmp")
        try {
            temporary.bufferedWriter(Charsets.UTF_8).use { writer ->
                lines.forEach { line ->
                    writer.write(line)
                    writer.newLine()
                }
            }
            if (!temporary.renameTo(log)) throw IOException("Cannot replace runtime log")
        } finally {
            temporary.delete()
        }
    }
}
