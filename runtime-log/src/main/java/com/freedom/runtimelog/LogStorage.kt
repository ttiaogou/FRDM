package com.freedom.runtimelog

import java.io.File
import java.io.IOException
import org.json.JSONObject

internal class LogStorage(internal val directory: File) {
    private val capacity = 100_000_000L
    private val log = File(directory, "runtime.jsonl")

    fun append(record: LogRecord) {
        if (!directory.isDirectory && !directory.mkdirs() && !directory.isDirectory) {
            throw IOException("Cannot create runtime log directory")
        }
        log.appendText(record.jsonLine() + "\n", Charsets.UTF_8)
        trim()
    }

    private fun sizeOf(file: File): Long =
        file.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    private fun evidencePath(line: String): String? =
        runCatching { JSONObject(line).optString("evidence") }.getOrNull()
            ?.takeIf { it.startsWith("faults/") && it.removePrefix("faults/").matches(Regex("[a-f0-9-]{36}")) }

    fun trim() {
        var used = sizeOf(directory)
        if (used <= capacity) return
        val lines = if (log.isFile) log.readLines(Charsets.UTF_8) else emptyList()
        val referenced = lines.mapNotNull(::evidencePath).toSet()
        // Old orphan evidence must not consume capacity indefinitely.
        File(directory, "faults").listFiles()?.forEach { folder ->
            if (used > capacity && "faults/" + folder.name !in referenced) {
                val bytes = sizeOf(folder)
                if (!folder.deleteRecursively()) throw IOException("Cannot remove orphan evidence")
                used -= bytes
            }
        }
        if (used <= capacity) return
        val oldest = lines.indices.sortedWith(compareBy<Int> {
            runCatching { JSONObject(lines[it]).getLong("timestamp") }.getOrDefault(Long.MIN_VALUE)
        }.thenBy { it })
        val removed = HashSet<Int>()
        for (index in oldest) {
            if (used <= capacity) break
            val line = lines[index]
            val relative = evidencePath(line)
            if (relative != null) {
                val folder = File(directory, relative)
                val bytes = sizeOf(folder)
                // Keep the record if its evidence cannot be removed.
                if (!folder.deleteRecursively()) break
                used -= bytes
            }
            removed.add(index)
            used -= line.toByteArray(Charsets.UTF_8).size + 1L
        }
        if (removed.isNotEmpty()) replaceLines(lines.filterIndexed { index, _ -> index !in removed })
        if (sizeOf(directory) > capacity) throw IOException("Runtime log capacity could not be enforced")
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
