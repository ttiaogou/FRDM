package com.freedom.runtimelog

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import java.io.File
import java.io.IOException
import java.security.DigestOutputStream
import java.security.MessageDigest
import org.json.JSONObject
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class ExportResult(
    val saved: Boolean,
    val cleared: Boolean,
    val error: String? = null
)

internal object LogExport {
    // Runs on the same serial file writer as append and evidence writes.
    fun save(storage: LogStorage, resolver: ContentResolver, destination: Uri): ExportResult {
        val directory = storage.directory
        val log = File(directory, "runtime.jsonl")
        val files: List<File>
        val retained: List<String>
        val exported: List<String>
        try {
            val lines = if (log.isFile) log.readLines(Charsets.UTF_8) else emptyList()
            val pending = storage.pendingEvidence.toSet()
            val partition = lines.partition { line ->
                runCatching { JSONObject(line).optString("evidence") in pending }.getOrDefault(false)
            }
            retained = partition.first
            exported = partition.second
            files = directory.walkTopDown().filter { file ->
                file.isFile && file != log && pending.none { file.relativeTo(directory).invariantSeparatorsPath.startsWith("$it/") }
            }.toList()
            val output = resolver.openOutputStream(destination, "wt")
                ?: throw IOException("Cannot open export destination")
            val writtenDigest = MessageDigest.getInstance("SHA-256")
            output.use { stream ->
                ZipOutputStream(DigestOutputStream(stream, writtenDigest)).use { zip ->
                    if (exported.isNotEmpty()) {
                        zip.putNextEntry(ZipEntry("runtime.jsonl"))
                        for (line in exported) zip.write((line + "\n").toByteArray(Charsets.UTF_8))
                        zip.closeEntry()
                    }
                    for (file in files) {
                        zip.putNextEntry(ZipEntry(file.relativeTo(directory).invariantSeparatorsPath))
                        file.inputStream().use { it.copyTo(zip) }
                        zip.closeEntry()
                    }
                }
            }
            val savedDigest = MessageDigest.getInstance("SHA-256")
            val saved = resolver.openInputStream(destination)
                ?: throw IOException("Cannot read saved export")
            saved.use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (count > 0) savedDigest.update(buffer, 0, count)
                }
            }
            if (!MessageDigest.isEqual(writtenDigest.digest(), savedDigest.digest())) {
                throw IOException("Saved export differs from written archive")
            }
        } catch (failure: Exception) {
            val removed = runCatching { DocumentsContract.deleteDocument(resolver, destination) }.getOrDefault(false)
            val detail = if (removed) "incomplete destination removed" else "incomplete destination may remain"
            return ExportResult(false, false, "${failure}; $detail")
        }

        // Clear only the exported snapshot; pending evidence remains writable.
        return try {
            if (log.isFile) storage.replaceLines(retained)
            for (file in files) {
                if (file.exists() && !file.delete()) {
                    throw IOException("Cannot clear exported file: " + file.name)
                }
            }
            File(directory, "faults").listFiles()?.forEach { folder ->
                if ("faults/" + folder.name !in storage.pendingEvidence && folder.isDirectory && folder.list()?.isEmpty() == true) folder.delete()
            }
            ExportResult(true, true)
        } catch (failure: Exception) {
            ExportResult(true, false, failure.toString())
        }
    }
}
