package com.freedom.runtimelog

import android.content.ContentResolver
import android.net.Uri
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class ExportResult(
    val saved: Boolean,
    val cleared: Boolean,
    val error: String? = null
)

internal object LogExport {
    // Runs on the same serial file writer as append and evidence writes.
    fun save(directory: File, resolver: ContentResolver, destination: Uri): ExportResult {
        val files: List<File>
        try {
            files = directory.walkTopDown().filter { it.isFile }.toList()
            val output = resolver.openOutputStream(destination, "wt")
                ?: throw IOException("Cannot open export destination")
            output.use { stream ->
                ZipOutputStream(stream).use { zip ->
                    for (file in files) {
                        zip.putNextEntry(ZipEntry(file.relativeTo(directory).invariantSeparatorsPath))
                        file.inputStream().use { it.copyTo(zip) }
                        zip.closeEntry()
                    }
                }
            }
        } catch (failure: Exception) {
            return ExportResult(false, false, failure.toString())
        }

        // Remove evidence directories as well as their contents so late callbacks
        // cannot recreate exported evidence. No new writes run during this operation.
        return try {
            val faults = File(directory, "faults")
            if (faults.exists() && !faults.deleteRecursively()) {
                throw IOException("Cannot clear exported fault evidence")
            }
            for (file in files) {
                if (file.exists() && !file.delete()) {
                    throw IOException("Cannot clear exported file: " + file.name)
                }
            }
            ExportResult(true, true)
        } catch (failure: Exception) {
            ExportResult(true, false, failure.toString())
        }
    }
}
