package com.freedom.runtimelog

import java.io.File
import java.io.IOException
import org.json.JSONObject

internal class LogStorage(internal val directory: File) {
    private val capacity = 100_000_000L
    private val log = File(directory, "runtime.jsonl")
    private var snapshotFiles: java.util.ArrayDeque<Pair<File, Long>>? = null
    private var snapshotBytes = 0L

    // All snapshot file mutations and export run on the serial writer.
    internal fun invalidateSnapshotInventory() {
        snapshotFiles = null
        snapshotBytes = 0L
    }

    fun append(record: LogRecord) {
        if (!directory.isDirectory && !directory.mkdirs() && !directory.isDirectory) {
            throw IOException("Cannot create runtime log directory")
        }
        log.appendText(record.jsonLine() + "\n", Charsets.UTF_8)
        trim()
    }

    fun appendSnapshot(snapshot: NodeSnapshot) {
        val folder = File(directory, "snapshots")
        if (!folder.isDirectory && !folder.mkdirs() && !folder.isDirectory) {
            throw IOException("Cannot create snapshot directory")
        }
        val files = snapshotFiles ?: java.util.ArrayDeque<Pair<File, Long>>().also { inventory ->
            val existing = folder.listFiles() ?: throw IOException("Cannot list snapshots")
            existing.filter { it.isFile }.sortedBy { it.lastModified() }.forEach {
                inventory.addLast(it to it.length())
            }
            snapshotBytes = inventory.sumOf { it.second }
            snapshotFiles = inventory
        }
        val started = android.os.SystemClock.elapsedRealtime()
        val file = File.createTempFile("snapshot-", ".json", folder)
        try {
            val data = snapshot.json()
            data.put("queueMs", started - snapshot.finished)
            val encoded = data.toString()
            val serialized = android.os.SystemClock.elapsedRealtime()
            file.writeText(encoded, Charsets.UTF_8)
            val written = android.os.SystemClock.elapsedRealtime()
            val metrics = JSONObject().put("timestamp", snapshot.timestamp)
                .put("file", file.name).put("bytes", file.length())
                .put("serializeMs", serialized - started).put("writeMs", written - serialized)
            append(LogRecord(snapshot.timestamp, "node-snapshot", "saved", metrics.toString(), false))
            val bytes = file.length()
            files.addLast(file to bytes)
            snapshotBytes += bytes
            while (snapshotBytes > capacity) {
                val (old, size) = files.first
                if (!old.delete()) throw IOException("Cannot rotate snapshot")
                files.removeFirst()
                snapshotBytes -= size
            }
        } catch (failure: Exception) {
            file.delete()
            invalidateSnapshotInventory()
            throw failure
        }
    }

    fun trim() {
        var used = log.length()
        if (used <= capacity) return
        val lines = if (log.isFile) log.readLines(Charsets.UTF_8) else emptyList()
        val oldest = lines.indices.sortedWith(compareBy<Int> {
            runCatching { JSONObject(lines[it]).getLong("timestamp") }.getOrDefault(Long.MIN_VALUE)
        }.thenBy { it })
        val removed = HashSet<Int>()
        for (index in oldest) {
            if (used <= capacity) break
            val line = lines[index]
            removed.add(index)
            used -= line.toByteArray(Charsets.UTF_8).size + 1L
        }
        if (removed.isNotEmpty()) replaceLines(lines.filterIndexed { index, _ -> index !in removed })
        if (log.length() > capacity) throw IOException("Runtime log capacity could not be enforced")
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
