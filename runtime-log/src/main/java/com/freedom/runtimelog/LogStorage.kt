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

    fun appendImage(record: LogRecord, bytes: ByteArray, length: Int) {
        appendImage(record) { output ->
            require(length in 1..bytes.size)
            output.write(bytes, 0, length)
        }
    }

    fun appendImage(record: LogRecord, write: (java.io.OutputStream) -> Unit) {
        val images = File(directory, "ocr")
        var file: File? = null
        try {
            if (!images.isDirectory && !images.mkdirs() && !images.isDirectory) {
                throw IOException("Cannot create OCR attachment directory")
            }
            file = File.createTempFile("ocr-", ".png", images)
            file.outputStream().use(write)
        } catch (failure: Exception) {
            file?.delete()
            append(record.copy(attachmentError = failure.javaClass.simpleName))
            return
        }
        val saved = requireNotNull(file)
        // Once the record is appended, the rolling cleanup owns its attachment.
        append(record.copy(attachment = saved.relativeTo(directory).invariantSeparatorsPath))
    }

    fun appendSnapshot(snapshot: NodeSnapshot) {
        val folder = File(directory, "snapshots")
        if (!folder.isDirectory && !folder.mkdirs() && !folder.isDirectory) {
            throw IOException("Cannot create snapshot directory")
        }
        val started = android.os.SystemClock.elapsedRealtime()
        val file = File.createTempFile("snapshot-", ".json", folder)
        val record: LogRecord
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
            record = LogRecord(snapshot.timestamp, "node-snapshot", "saved", metrics.toString(), false,
                attachment = file.relativeTo(directory).invariantSeparatorsPath)
        } catch (failure: Exception) {
            file.delete()
            throw failure
        }
        append(record)
    }

    fun trim() {
        var used = directory.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        if (used <= capacity) return
        val lines = if (log.isFile) log.readLines(Charsets.UTF_8) else emptyList()
        val attachments = listOf("ocr", "snapshots").flatMap { folder ->
            File(directory, folder).listFiles()?.filter { it.isFile }.orEmpty()
        }.associateBy { it.relativeTo(directory).invariantSeparatorsPath }
        val references = lines.map { line ->
            runCatching {
                val record = JSONObject(line)
                val attachment = record.optString("attachment")
                if (attachment.isNotEmpty() && !record.isNull("attachment")) attachment
                else if (record.optString("source") == "node-snapshot" &&
                    record.optString("action") == "saved") {
                    val name = JSONObject(record.optString("result")).optString("file")
                    if (name.isNotEmpty() && File(name).name == name &&
                        name.startsWith("snapshot-") && name.endsWith(".json")) "snapshots/$name"
                    else ""
                } else ""
            }.getOrDefault("")
        }
        val counts = references.groupingBy { it }.eachCount().toMutableMap()
        for ((name, file) in attachments) {
            if (name !in counts) {
                val size = file.length()
                if (!file.delete()) throw IOException("Cannot remove orphan attachment")
                used -= size
            }
        }
        val oldest = lines.indices.sortedWith(compareBy<Int> {
            runCatching { JSONObject(lines[it]).getLong("timestamp") }.getOrDefault(Long.MIN_VALUE)
        }.thenBy { it })
        val removed = HashSet<Int>()
        val expired = ArrayList<File>()
        for (index in oldest) {
            if (used <= capacity) break
            removed.add(index)
            used -= lines[index].toByteArray(Charsets.UTF_8).size + 1L
            val name = references[index]
            val remaining = counts.getValue(name) - 1
            counts[name] = remaining
            if (remaining == 0) attachments[name]?.let {
                expired.add(it)
                used -= it.length()
            }
        }
        // Remove references before deleting their files, never the reverse.
        if (removed.isNotEmpty()) replaceLines(lines.filterIndexed { index, _ -> index !in removed })
        for (file in expired) {
            if (file.exists() && !file.delete()) throw IOException("Cannot remove expired attachment")
        }
        if (directory.walkTopDown().filter { it.isFile }.sumOf { it.length() } > capacity) {
            throw IOException("Runtime log capacity could not be enforced")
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
