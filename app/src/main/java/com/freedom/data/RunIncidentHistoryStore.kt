package com.freedom.data

import com.freedom.core.logging.RunIncidentEvidencePolicy.Outcome
import java.io.File
import org.json.JSONObject
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Independent bounded incident retention. Normal run pruning may delete a source
 * only after the incident-only copy is atomically published and verified.
 */
internal class RunIncidentHistoryStore(
    private val root: File,
    private val maxRuns: Int = MAX_RUNS,
    private val maxBytes: Long = MAX_BYTES
) {
    companion object {
        const val DIRECTORY = "incident_history"
        const val MAX_RUNS = 20
        // A single full run may contain 128 MiB of nodes plus screenshots and incident metadata.
        // Keep fault history independent of the unchanged normal-run rolling budget.
        const val MAX_BYTES = 512L * 1024L * 1024L
        const val RETENTION_MARKER = "incident_retention.json"

        private fun safeId(id: String) = id.matches(Regex("[A-Za-z0-9._-]{1,120}")) && id != "." && id != ".."
        private fun size(dir: File): Long = dir.walkTopDown().filter(File::isFile).sumOf(File::length)
        internal fun retentionPriority(dir: File): Int {
            val incidents = RunIncidentEvidenceStore.directories(dir)
            if (RunIncidentEvidenceStore.pageEvidenceFiles(dir).isNotEmpty() || incidents.any {
                    RunIncidentEvidenceStore.transactionState(it) != Outcome.RESOLVED
                }) return 2
            return if (incidents.isEmpty()) 0 else 1
        }
    }

    /** A failed copy, manifest or verification must leave the original run untouched. */
    fun preserve(run: File, writeManifest: (File) -> Unit): Boolean {
        val incidents = RunIncidentEvidenceStore.directories(run)
        if (incidents.isEmpty() && RunIncidentEvidenceStore.pageEvidenceFiles(run).isEmpty()) return true
        if (!safeId(run.name)) return false
        val target = File(root, run.name)
        val pending = File(root, ".${run.name}.pending")
        return runCatching {
            check(root.isDirectory || root.mkdirs())
            val sourceFiles = RunIncidentEvidenceStore.files(run) +
                listOf(File(run, "incidents/index.json")).filter(File::isFile)
            val contextHashes = referencedContextHashes(incidents)
            val contextRows = matchingContextRows(File(run, "ai_context_diagnostics.jsonl"), contextHashes)
            fun matchesCopy(destination: File): Boolean =
                File(destination, RETENTION_MARKER).isFile && File(destination, "diagnostic_manifest.json").isFile &&
                    incidents.all { File(destination, it.relativeTo(run).invariantSeparatorsPath).isDirectory } &&
                    sourceFiles.all { source ->
                        val copy = File(destination, source.relativeTo(run).invariantSeparatorsPath)
                        copy.isFile && source.length() == copy.length() && sameContent(source, copy)
                    } && (contextHashes.isEmpty() ||
                        matchingContextRows(File(destination, "ai_context_diagnostics.jsonl"), contextHashes) == contextRows)
            if (target.exists()) return@runCatching size(target) <= maxBytes && matchesCopy(target)
            check(!pending.exists() || pending.deleteRecursively())
            val required = sourceFiles.sumOf(File::length) + contextRows.sumOf { it.toByteArray(Charsets.UTF_8).size.toLong() + 1L }
            // Never publish a copy that would be ineligible for retention on its own.
            // The caller must keep the primary source when admission fails.
            check(required <= maxBytes) { "INCIDENT_HISTORY_SINGLE_RUN_OVER_BUDGET" }
            check(required <= root.usableSpace) { "INCIDENT_HISTORY_COPY_SPACE_UNAVAILABLE" }
            check(pending.mkdirs())
            try {
                // Preserve all known incident directories, including a partially written one.
                for (incident in incidents) {
                    val destination = File(pending, incident.relativeTo(run).invariantSeparatorsPath)
                    check(destination.mkdirs() || destination.isDirectory)
                }
                for (file in sourceFiles) {
                    val destination = File(pending, file.relativeTo(run).invariantSeparatorsPath)
                    destination.parentFile?.mkdirs()
                    file.copyTo(destination, overwrite = false)
                }
                if (contextRows.isNotEmpty()) {
                    File(pending, "ai_context_diagnostics.jsonl").writeText(contextRows.joinToString("\n", postfix = "\n"), Charsets.UTF_8)
                }
                File(pending, RETENTION_MARKER).writeText(
                    """{"schemaVersion":1,"scope":"INCIDENTS_ONLY","normalRunRetained":false,"sourceRunId":"${run.name}","sourceFinishedAt":${File(run, "diagnostic_report.json").lastModified()},"retainedAt":${System.currentTimeMillis()}}"""
                )
                File(pending, RETENTION_MARKER).setLastModified(
                    File(run, "diagnostic_report.json").lastModified().takeIf { it > 0L } ?: run.lastModified()
                )
                writeManifest(pending)
                check(matchesCopy(pending))
                check(size(pending) <= maxBytes) { "INCIDENT_HISTORY_SINGLE_RUN_OVER_BUDGET" }
                Files.move(pending.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
                true
            } finally {
                if (pending.exists()) pending.deleteRecursively()
            }
        }.getOrDefault(false)
    }

    // Preserve only rows explicitly referenced by sealed incident evidence.
    // Hash, not the advisory original line number, identifies a row after compaction.
    private fun referencedContextHashes(incidents: List<File>): Set<String> = buildSet {
        for (incident in incidents) {
            val evidence = File(incident, "evidence.json")
            if (!evidence.isFile) continue
            val refs = JSONObject(evidence.readText(Charsets.UTF_8)).optJSONObject("aiContextReferences")
                ?.optJSONArray("references") ?: continue
            for (i in 0 until refs.length()) {
                val ref = refs.getJSONObject(i)
                val hash = ref.getString("recordSha256")
                check(hash.matches(Regex("[0-9a-f]{64}")))
                add(hash)
            }
        }
    }

    private fun matchingContextRows(file: File, hashes: Set<String>): List<String> {
        if (hashes.isEmpty()) return emptyList()
        check(file.isFile && file.length() <= RunDiagnosticsManager.AI_CONTEXT_RUN_LIMIT)
        val rows = linkedMapOf<String, String>()
        file.useLines(Charsets.UTF_8) { lines ->
            lines.forEach { line ->
                val hash = RunIncidentEvidenceStore.digestBytes(line.toByteArray(Charsets.UTF_8))
                if (hash in hashes) rows.putIfAbsent(hash, line)
            }
        }
        check(rows.keys == hashes)
        return rows.values.toList()
    }

    private fun sameContent(a: File, b: File): Boolean {
        a.inputStream().buffered().use { first ->
            b.inputStream().buffered().use { second ->
                val x = ByteArray(8192)
                val y = ByteArray(8192)
                val left = java.io.DataInputStream(first)
                val right = java.io.DataInputStream(second)
                var remaining = a.length()
                while (remaining > 0L) {
                    val count = minOf(remaining, x.size.toLong()).toInt()
                    left.readFully(x, 0, count)
                    right.readFully(y, 0, count)
                    for (index in 0 until count) if (x[index] != y[index]) return false
                    remaining -= count
                }
                return left.read() == -1 && right.read() == -1
            }
        }
    }

    data class PruneSummary(
        val resolvedRuns: Long, val unresolvedRuns: Long, val removedBytes: Long,
        val failedRuns: Long, val protectedSkippedRuns: Long,
        val remainingBytes: Long, val remainingRuns: Int, val overBudget: Boolean
    )

    /** Resolved histories first; never evict a protected run even at the existing cap.
     * The optional summary is fixed-size and reports exact successful removals and failures. */
    fun prune(protectedRunIds: Set<String> = emptySet(), onSummary: (PruneSummary) -> Unit = {}): Int {
        val directories = root.listFiles().orEmpty().filter {
            it.isDirectory && !it.name.startsWith(".") && safeId(it.name) && File(it, RETENTION_MARKER).isFile
        }.sortedWith(compareBy<File> { retentionPriority(it) }.thenBy {
            File(it, RETENTION_MARKER).lastModified()
        }.thenBy { it.name })
        var remaining = directories.size
        var total = directories.sumOf(::size)
        var removed = 0
        var resolved = 0L
        var unresolved = 0L
        var removedBytes = 0L
        var failed = 0L
        var protected = 0L
        for (directory in directories) {
            if (remaining <= maxRuns && total <= maxBytes) break
            if (directory.name in protectedRunIds) { protected++; continue }
            val bytes = size(directory)
            val priority = retentionPriority(directory)
            if (directory.deleteRecursively()) {
                total = (total - bytes).coerceAtLeast(0L)
                remaining--
                removed++
                removedBytes += bytes
                if (priority < 2) resolved++ else unresolved++
            } else {
                failed++
                total = (total - (bytes - size(directory)).coerceAtLeast(0L)).coerceAtLeast(0L)
            }
        }
        onSummary(PruneSummary(resolved, unresolved, removedBytes, failed, protected,
            total, remaining, remaining > maxRuns || total > maxBytes))
        return removed
    }
}
