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
            append(record.copy(result = record.result + "; attachment unavailable: " + failure.javaClass.simpleName))
            return
        }
        val saved = requireNotNull(file)
        // Once the record is appended, the rolling cleanup owns its attachment.
        append(record.copy(attachment = saved.relativeTo(directory).invariantSeparatorsPath))
    }

    fun trim() {
        var used = directory.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        if (used <= capacity) return
        val lines = if (log.isFile) log.readLines(Charsets.UTF_8) else emptyList()
        val images = File(directory, "ocr")
        val attachments = images.listFiles()?.filter { it.isFile }?.associateBy {
            it.relativeTo(directory).invariantSeparatorsPath
        }.orEmpty()
        val references = lines.map { line ->
            runCatching { JSONObject(line).optString("attachment") }.getOrDefault("")
        }
        val counts = references.groupingBy { it }.eachCount().toMutableMap()
        for ((name, file) in attachments) {
            if (name !in counts) {
                val size = file.length()
                if (!file.delete()) throw IOException("Cannot remove orphan OCR attachment")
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
            if (file.exists() && !file.delete()) throw IOException("Cannot remove expired OCR attachment")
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
