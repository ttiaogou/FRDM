package com.freedom.ui.logs

import java.io.BufferedOutputStream
import com.freedom.core.logging.RunDiagnosticInput
import com.freedom.core.logging.RunLogCategory
import com.freedom.core.logging.RunLogLevel
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.StandardCopyOption
import java.nio.file.Files
import java.security.MessageDigest
import java.util.zip.CRC32
import java.util.zip.CheckedInputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.json.JSONArray
import org.json.JSONObject

/** A completed, independently sealed AI session-collection run. */
internal data class SessionSampleArchive(
    val file: File,
    val runId: String,
    val startedAtMillis: Long?,
    val finishedAtMillis: Long?,
    val sessionListCount: Int,
    val chatBatchCount: Int,
    val entryNames: List<String>,
    val archiveIntegrityStatus: String? = null,
    val captureWarnings: List<String> = emptyList(),
    val recoveredAfterProcessRestart: Boolean = false,
    val nodeTreeCaptureCount: Int = 0,
    val selectorDiagnosticCount: Int = 0,
    val diagnosticRunId: String? = null
) {
    val durationMillis: Long
        get() {
            val start = startedAtMillis ?: return 0L
            val end = finishedAtMillis ?: return 0L
            return (end - start).coerceAtLeast(0L)
        }

    val contentLabels: List<String>
        get() = buildList {
            if ("run.jsonl" in entryNames) add("运行元信息")
            if (archiveIntegrityStatus != null) add("归档文件清单与 SHA-256 完整性证据")
            else if ("archive_manifest.json" in entryNames) add("归档清单存在但格式无法识别")
            if (recoveredAfterProcessRestart) add("进程中断后自动恢复封存")
            val captureOnlyWarnings = captureWarnings - setOf(
                "PROCESS_INTERRUPTED_RECOVERED", "ARCHIVE_SEAL_RESUMED_AFTER_PROCESS_RESTART"
            )
            if (captureOnlyWarnings.isNotEmpty()) add("采集数据存在截断或写入告警")
            if ("runtime_logs.txt" in entryNames || "runtime_logs.jsonl" in entryNames) add("本次运行日志")
            if (!diagnosticRunId.isNullOrBlank()) add("关联的运行诊断报告与事件记录（可随采集包一起导出）")
            if ("event_timeline.jsonl" in entryNames) add("脱敏无障碍事件时间线")
            if ("node_search.jsonl" in entryNames && selectorDiagnosticCount == 0) add("节点查找诊断")
            if ("session_lists.jsonl" in entryNames) add("会话列表样本")
            if ("session_navigation.jsonl" in entryNames) add("会话导航与标题诊断")
            if ("chat_samples.jsonl" in entryNames) add("聊天消息与 OCR 识别结果")
            if (entryNames.any { it.startsWith("screenshots/") || it.endsWith("_screenshots.jsonl") }) {
                add("截图文件及截图索引")
            }
            if (entryNames.any { it.startsWith("message_crops/") }) add("消息裁剪图")
            if (nodeTreeCaptureCount > 0) add("无障碍节点树 ${nodeTreeCaptureCount} 份及结构差异证据")
            if (selectorDiagnosticCount > 0) add("Selector 查询诊断 ${selectorDiagnosticCount} 条")
            val known = setOf(
                "run.jsonl", "run_manifest.json", "run_recovery.json", "archive_manifest.json", "runtime_logs.txt", "runtime_logs.jsonl",
                "event_timeline.jsonl", "node_search.jsonl", "session_lists.jsonl",
                "session_navigation.jsonl", "chat_samples.jsonl", "session_list_screenshots.jsonl",
                "chat_sample_screenshots.jsonl", "node_trees"
            )
            val hasOther = entryNames.any { name ->
                name !in known && !name.startsWith("screenshots/") &&
                    !name.startsWith("message_crops/") && !name.startsWith("node_trees/")
            }
            if (hasOther) add("其他采集文件")
        }

    fun durationLabel(): String {
        if (durationMillis <= 0L) return "时长未知"
        val totalSeconds = durationMillis / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0) "%d小时%02d分%02d秒".format(hours, minutes, seconds)
        else "%02d分%02d秒".format(minutes, seconds)
    }

    fun sampleCountLabel(): String =
        "会话列表 ${sessionListCount} 次 · 聊天批次 ${chatBatchCount} 次 · " +
            "节点树 ${nodeTreeCaptureCount} 份 · Selector 诊断 ${selectorDiagnosticCount} 条"
}

/** Reads the sealed per-run ZIPs and builds a combined ZIP without modifying source archives. */
internal object SessionSampleArchiveManager {
    enum class SourceKind { SAMPLE, DIAGNOSTIC, RETAINED_INCIDENT, OCR_TEST }
    data class ExportSource(val file: File, val runId: String, val kind: SourceKind, val fingerprint: String)
    data class ExportReceipt(val zipSha256: String, val sources: List<ExportSource>)
    data class CleanupResult(val deleted: Int, val retained: Int, val failed: Int)
    data class PendingExport(val archive: File, val receipt: ExportReceipt, val sizeBytes: Long,
                             val recoveryOnly: Boolean = false) {
        val pickerToken: String get() = if (recoveryOnly) "recovery:" + archive.name + ":" + receipt.zipSha256 else archive.name
    }
    class ExportReadbackMismatch : IllegalStateException("已保存 ZIP 回读校验失败，原始数据未清理")
    enum class DeliveryFailure {
        DOCUMENT_IDENTITY_UNCONFIRMED, WRITE_DESCRIPTOR_NOT_FILE, WRITE_SYNC_FAILED,
        WRITE_DESCRIPTOR_SIZE_MISMATCH, DOCUMENT_METADATA_UNAVAILABLE, DOCUMENT_IDENTITY_CHANGED,
        DOCUMENT_SIZE_UNCONFIRMED, DOCUMENT_SIZE_MISMATCH, FINAL_DESCRIPTOR_UNAVAILABLE,
        FINAL_DESCRIPTOR_SIZE_MISMATCH, FINAL_DESCRIPTOR_IDENTITY_MISMATCH, FINAL_READBACK_MISMATCH
    }
    class ExportDeliveryUnconfirmed(val code: DeliveryFailure, cause: Throwable? = null) :
        IllegalStateException(code.name, cause)

    /** These are observations of the chosen document, not a guessed public filesystem path. */
    data class DocumentEvidence(val provider: String, val identityHash: String,
                                val displayNameHash: String, val sizeBytes: Long?)
    data class DescriptorReadback(val stream: InputStream, val statBytes: Long, val backingIdentityHash: String)
    data class FinalDeliveryProbe(
        val initial: DocumentEvidence,
        val syncedBytes: Long?,
        val syncedIdentityHash: String?,
        val queryDocument: () -> DocumentEvidence,
        val reopenDescriptor: () -> DescriptorReadback,
        val onMetadata: (DocumentEvidence) -> Unit = {},
        val onDescriptor: (Long, String) -> Unit = { _, _ -> },
        val onReadback: (Long, String) -> Unit = { _, _ -> }
    )

    private fun deliveryCheck(condition: Boolean, failure: DeliveryFailure) {
        if (!condition) throw ExportDeliveryUnconfirmed(failure)
    }

    /** A different descriptor is opened after the writer and the first readback are closed.
     * The provider must report the same document and positive matching size both before and
     * after that independent open. Missing/zero/unstable observations never authorize cleanup.
     * SAF does not guarantee remote durability or future availability.
     */
    private fun verifyFinalDelivery(receipt: ExportReceipt, size: Long, probe: FinalDeliveryProbe) {
        val first = probe.initial
        deliveryCheck(first.provider.isNotBlank() &&
            first.identityHash.matches(Regex("[a-f0-9]{64}")) &&
            first.displayNameHash.matches(Regex("[a-f0-9]{64}")),
            DeliveryFailure.DOCUMENT_IDENTITY_UNCONFIRMED)
        deliveryCheck(probe.syncedBytes == size && size > 0L, DeliveryFailure.WRITE_DESCRIPTOR_SIZE_MISMATCH)
        deliveryCheck(probe.syncedIdentityHash?.matches(Regex("[a-f0-9]{64}")) == true,
            DeliveryFailure.WRITE_DESCRIPTOR_NOT_FILE)
        fun verifyMetadata() {
            val observed = probe.queryDocument()
            probe.onMetadata(observed)
            deliveryCheck(observed.provider == first.provider && observed.identityHash == first.identityHash &&
                observed.displayNameHash == first.displayNameHash, DeliveryFailure.DOCUMENT_IDENTITY_CHANGED)
            val reported = observed.sizeBytes
            deliveryCheck(reported != null && reported >= 0L, DeliveryFailure.DOCUMENT_SIZE_UNCONFIRMED)
            deliveryCheck(reported == size, DeliveryFailure.DOCUMENT_SIZE_MISMATCH)
        }
        verifyMetadata()
        val reopened = probe.reopenDescriptor()
        reopened.stream.use { input ->
            probe.onDescriptor(reopened.statBytes, reopened.backingIdentityHash)
            deliveryCheck(reopened.statBytes == size, DeliveryFailure.FINAL_DESCRIPTOR_SIZE_MISMATCH)
            deliveryCheck(reopened.backingIdentityHash == probe.syncedIdentityHash,
                DeliveryFailure.FINAL_DESCRIPTOR_IDENTITY_MISMATCH)
            val (hash, bytes) = digestAndSize(input)
            probe.onReadback(bytes, hash)
            deliveryCheck(bytes == size && hash == receipt.zipSha256, DeliveryFailure.FINAL_READBACK_MISMATCH)
        }
        verifyMetadata()
    }

    // One app-private retry slot; no additional export writer or evidence stream.
    private const val PENDING_NAME = "pending.json"
    private const val RECOVERY_DIRECTORY = "recovery"
    private const val RECOVERY_MARKER = "latest.json"
    // New recovery-only budget; the existing source, packing and pending budgets are unchanged.
    internal const val MAX_RECOVERY_BYTES = 512L * 1024 * 1024
    enum class RecoveryFailure { CAPACITY, SNAPSHOT_INVALID, PUBLISH_FAILED }
    class ExportRecoveryUnconfirmed(val code: RecoveryFailure, cause: Throwable? = null) :
        IllegalStateException(code.name, cause)
    private val exportNamePattern = Regex("""Freedom-运行诊断与会话采集-\d{8}-\d{6}-\d{3}\.zip""")

    // Observation only: this vocabulary cannot authorize writing, cleanup or retry.
    enum class ExportStage {
        STARTED, ARCHIVE_VERIFIED, PICKER_OPENED, PICKER_STATE_RESTORED, PICKER_RETURNED,
        TRANSACTION_RESTORED, RETRY_REQUESTED, WRITE_STARTED, WRITE_COMPLETED,
        READBACK_MEASURED, READBACK_VERIFIED, DOCUMENT_IDENTIFIED, WRITE_SYNCED,
        FINAL_METADATA_MEASURED, FINAL_DESCRIPTOR_OPENED, FINAL_READBACK_MEASURED,
        FINAL_DELIVERY_VERIFIED, RECOVERY_PUBLISHED, RECOVERY_REPLAY_REQUESTED,
        CLEANUP_COMPLETED, COMPLETED, CANCELLED, FAILED
    }
    enum class ExportPhase {
        PREPARE, PACKAGING, SNAPSHOT_PUBLISH, PICKER_LAUNCH, PICKER_CALLBACK,
        TRANSACTION_RESTORE, RETRY_LOAD, DOCUMENT_IDENTITY, WRITE, READBACK, FINAL_DELIVERY, RECOVERY_PUBLISH, CLEANUP
    }
    enum class ExportOutcome { OBSERVED, SUCCEEDED, FAILED, PARTIAL, CANCELLED, REJECTED }
    enum class DestinationDisposition { NOT_ATTEMPTED, REMOVED, NOT_REMOVED, UNCONFIRMED, VERIFIED_RETAINED }
    data class ExportFacts(
        val expectedBytes: Long? = null,
        val expectedSha256: String? = null,
        val copiedBytes: Long? = null,
        val readbackBytes: Long? = null,
        val readbackSha256: String? = null,
        val verified: Boolean? = null,
        val destination: DestinationDisposition? = null,
        val cleanup: CleanupResult? = null,
        val displayCleared: Boolean? = null,
        val pickerResultCode: Int? = null,
        val errorType: String? = null,
        val provider: String? = null,
        val documentIdentityHash: String? = null,
        val documentNameHash: String? = null,
        val documentBytes: Long? = null,
        val syncedBytes: Long? = null,
        val syncedIdentityHash: String? = null,
        val finalDescriptorBytes: Long? = null,
        val finalDescriptorIdentityHash: String? = null,
        val finalReadbackBytes: Long? = null,
        val finalReadbackSha256: String? = null,
        val deliveryFailure: DeliveryFailure? = null,
        val recoveryFailure: RecoveryFailure? = null,
        val recoveryOnly: Boolean? = null,
        val recoveryBytes: Long? = null
    )

    /** Only generated transaction identities and measured facts enter the existing observation sink.
     * No destination URI, source paths, exception message, chat content or fabricated page context.
     */
    fun exportObservation(
        archiveName: String?,
        stage: ExportStage,
        phase: ExportPhase,
        outcome: ExportOutcome = ExportOutcome.OBSERVED,
        facts: ExportFacts = ExportFacts()
    ): RunDiagnosticInput {
        val id = archiveName?.takeIf(exportNamePattern::matches)
            ?.removePrefix("Freedom-运行诊断与会话采集-")?.removeSuffix(".zip")?.let { "export-$it" }
        val errorType = facts.errorType?.takeIf { it.matches(Regex("[A-Za-z0-9_]{1,80}")) }
        val expectedHash = facts.expectedSha256?.takeIf { it.matches(Regex("[a-f0-9]{64}")) }
        val readbackHash = facts.readbackSha256?.takeIf { it.matches(Regex("[a-f0-9]{64}")) }
        val type = "EXPORT_" + stage.name
        val level = when (outcome) {
            ExportOutcome.FAILED -> RunLogLevel.ERROR
            ExportOutcome.PARTIAL, ExportOutcome.REJECTED -> RunLogLevel.WARN
            else -> RunLogLevel.INFO
        }
        val message = buildString {
            append(type).append(";scope=GLOBAL_EXPORT;transaction=").append(id ?: "UNOBSERVED")
            append(";phase=").append(phase.name).append(";outcome=").append(outcome.name)
            append(";expectedBytes=").append(facts.expectedBytes ?: "UNOBSERVED")
            append(";copiedBytes=").append(facts.copiedBytes ?: "UNOBSERVED")
            append(";readbackBytes=").append(facts.readbackBytes ?: "UNOBSERVED")
            expectedHash?.let { append(";expectedSha256=").append(it) }
            readbackHash?.let { append(";readbackSha256=").append(it) }
            facts.verified?.let { append(";verified=").append(it) }
            facts.destination?.let { append(";destinationDisposition=").append(it.name) }
            facts.pickerResultCode?.let { append(";pickerResultCode=").append(it) }
            facts.cleanup?.let {
                append(";deleted=").append(it.deleted).append(";retained=").append(it.retained)
                append(";cleanupFailed=").append(it.failed)
            }
            facts.displayCleared?.let { append(";displayCleared=").append(it) }
            errorType?.let { append(";errorType=").append(it) }
            facts.provider?.takeIf { it.matches(Regex("[A-Za-z0-9_.-]{1,120}")) }?.let { append(";provider=").append(it) }
            facts.documentIdentityHash?.takeIf { it.matches(Regex("[a-f0-9]{64}")) }?.let { append(";documentIdentityHash=").append(it) }
            facts.documentNameHash?.takeIf { it.matches(Regex("[a-f0-9]{64}")) }?.let { append(";documentNameHash=").append(it) }
            append(";documentBytes=").append(facts.documentBytes ?: "UNOBSERVED")
            append(";syncedBytes=").append(facts.syncedBytes ?: "UNOBSERVED")
            facts.syncedIdentityHash?.takeIf { it.matches(Regex("[a-f0-9]{64}")) }?.let { append(";syncedIdentityHash=").append(it) }
            append(";finalDescriptorBytes=").append(facts.finalDescriptorBytes ?: "UNOBSERVED")
            facts.finalDescriptorIdentityHash?.takeIf { it.matches(Regex("[a-f0-9]{64}")) }?.let { append(";finalDescriptorIdentityHash=").append(it) }
            append(";finalReadbackBytes=").append(facts.finalReadbackBytes ?: "UNOBSERVED")
            facts.finalReadbackSha256?.takeIf { it.matches(Regex("[a-f0-9]{64}")) }?.let { append(";finalReadbackSha256=").append(it) }
            facts.deliveryFailure?.let { append(";deliveryFailure=").append(it.name) }
            facts.recoveryFailure?.let { append(";recoveryFailure=").append(it.name) }
            facts.recoveryOnly?.let { append(";recoveryOnly=").append(it) }
            facts.recoveryBytes?.let { append(";recoveryBytes=").append(it) }
        }
        return RunDiagnosticInput(eventType = type, level = level, category = RunLogCategory.ARCHIVE,
            component = "CollectionExport", message = message, taskId = "COLLECTION_EXPORT",
            traceId = id, requestId = id, actionId = id, result = outcome.name, reason = phase.name,
            errorType = errorType, evidenceMissingReason = if (level == RunLogLevel.ERROR || level == RunLogLevel.WARN)
                "NON_PAGE_EXPORT_TRANSACTION" else null)
    }

    private fun pendingName(directory: File): String? {
        val marker = File(directory, PENDING_NAME)
        if (!marker.isFile) return null
        check(!Files.isSymbolicLink(marker.toPath()))
        return JSONObject(marker.readText(Charsets.UTF_8)).getString("archive").also {
            check(exportNamePattern.matches(it)) { "无效的待导出文件名" }
        }
    }

    /** Only an explicit fresh export supersedes the previous retry snapshot. */
    fun prepareFreshExport(directory: File) {
        check(directory.isDirectory || directory.mkdirs()) { "无法创建导出事务目录" }
        check(!Files.isSymbolicLink(directory.toPath()))
        val marker = File(directory, PENDING_NAME)
        if (marker.exists()) check(marker.delete()) { "无法释放上次导出凭证" }
        val children = checkNotNull(directory.listFiles()) { "无法读取导出事务目录" }
        children.filter { exportNamePattern.matches(it.name) || it.name == PENDING_NAME + ".tmp" }
            .forEach { check(it.delete()) { "无法释放上次导出快照" } }
    }

    /** Publish only a complete immutable archive and its receipt, before opening SAF. */
    fun savePendingExport(archive: File, receipt: ExportReceipt): PendingExport {
        val directory = checkNotNull(archive.parentFile)
        check(exportNamePattern.matches(archive.name) && directChild(directory, archive))
        val pending = PendingExport(archive, receipt, archive.length())
        verifyPendingArchive(pending)
        val sources = JSONArray()
        receipt.sources.forEach { source ->
            sources.put(JSONObject().put("path", source.file.absolutePath)
                .put("runId", source.runId).put("kind", source.kind.name)
                .put("fingerprint", source.fingerprint))
        }
        val marker = JSONObject().put("version", 1).put("archive", archive.name)
            .put("sizeBytes", pending.sizeBytes).put("sha256", receipt.zipSha256).put("sources", sources)
        val temp = File(directory, PENDING_NAME + ".tmp")
        try {
            FileOutputStream(temp).use { stream ->
                stream.write(marker.toString().toByteArray(Charsets.UTF_8))
                stream.fd.sync()
            }
            Files.move(temp.toPath(), File(directory, PENDING_NAME).toPath(),
                StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            if (temp.exists()) temp.delete()
        }
        return pending
    }

    /** An Activity recreation must match its own picker token, never borrow a newer export. */
    fun loadPendingExport(directory: File, expectedName: String? = null): PendingExport? {
        val name = pendingName(directory) ?: return null
        if (expectedName != null && name != expectedName) return null
        val marker = JSONObject(File(directory, PENDING_NAME).readText(Charsets.UTF_8))
        check(marker.getInt("version") == 1)
        val sha = marker.getString("sha256")
        check(sha.matches(Regex("[a-f0-9]{64}")))
        val array = marker.getJSONArray("sources")
        val sources = (0 until array.length()).map { index ->
            val source = array.getJSONObject(index)
            val id = source.getString("runId")
            val fingerprint = source.getString("fingerprint")
            check(safeDiagnosticId(id) && fingerprint.matches(Regex("[a-f0-9]{64}")))
            ExportSource(File(source.getString("path")), id,
                SourceKind.valueOf(source.getString("kind")), fingerprint)
        }
        return PendingExport(File(directory, name), ExportReceipt(sha, sources),
            marker.getLong("sizeBytes")).also(::verifyPendingArchive)
    }

    private data class RecoveryPointer(val slot: String, val name: String, val sha: String, val bytes: Long)

    private fun recoveryRoot(directory: File): File = File(directory, RECOVERY_DIRECTORY).also {
        check(directChild(directory, it))
    }

    private fun readRecoveryPointer(root: File): RecoveryPointer? {
        val marker = File(root, RECOVERY_MARKER)
        check(directChild(root, marker))
        if (!marker.exists()) return null
        check(marker.isFile && marker.length() in 1L..4096L)
        val json = JSONObject(marker.readText(Charsets.UTF_8))
        check(json.getInt("version") == 1)
        return RecoveryPointer(json.getString("slot"), json.getString("archive"),
            json.getString("sha256"), json.getLong("sizeBytes")).also {
            check(it.slot in setOf("a", "b") && exportNamePattern.matches(it.name) &&
                it.sha.matches(Regex("[a-f0-9]{64}")) && it.bytes in 1L..MAX_RECOVERY_BYTES)
        }
    }

    /** Recovery has no source deletion receipt, and is never selected implicitly. */
    fun loadRecoveryExport(directory: File): PendingExport? {
        val root = recoveryRoot(directory)
        val pointer = readRecoveryPointer(root) ?: return null
        val slot = File(root, pointer.slot)
        check(directChild(root, slot) && slot.isDirectory)
        return PendingExport(File(slot, pointer.name), ExportReceipt(pointer.sha, emptyList()),
            pointer.bytes, recoveryOnly = true).also(::verifyPendingArchive)
    }

    fun loadPickerExport(directory: File, token: String): PendingExport? =
        if (token.startsWith("recovery:")) loadRecoveryExport(directory)?.takeIf { it.pickerToken == token }
        else loadPendingExport(directory, token)

    /** Only the existing cleanup gate invokes publication, after external final verification.
     * Stage into the inactive slot, sync and re-read, then atomically replace the tiny pointer.
     * A crash or copy failure before the pointer swap cannot replace the last good recovery.
     * At most two slot files during replacement (one committed, one staging); no history queue.
     */
    private fun publishRecovery(pending: PendingExport) {
        check(!pending.recoveryOnly)
        if (pending.sizeBytes !in 1L..MAX_RECOVERY_BYTES)
            throw ExportRecoveryUnconfirmed(RecoveryFailure.CAPACITY)
        try {
            verifyPendingArchive(pending)
            check(exportNamePattern.matches(pending.archive.name))
            val directory = checkNotNull(pending.archive.parentFile)
            check(loadPendingExport(directory, pending.archive.name) == pending)
            val root = recoveryRoot(directory)
            check(root.isDirectory || root.mkdir())
            val previous = readRecoveryPointer(root)
            val slotName = if (previous?.slot == "a") "b" else "a"
            val slot = File(root, slotName)
            check(directChild(root, slot))
            fun clearSlot(target: File) {
                check(directChild(root, target))
                if (!target.exists()) return
                check(target.isDirectory)
                val children = checkNotNull(target.listFiles())
                children.forEach { child ->
                    check(directChild(target, child) && child.isFile && exportNamePattern.matches(child.name))
                    check(child.delete()) { "无法回收非活动恢复槽" }
                }
                check(target.delete())
            }
            clearSlot(slot)
            check(slot.mkdir())
            val staged = File(slot, pending.archive.name)
            check(directChild(slot, staged))
            FileOutputStream(staged).use { output ->
                val copied = pending.archive.inputStream().use { it.copyTo(output) }
                check(copied == pending.sizeBytes)
                output.flush()
                output.fd.sync()
            }
            val recovery = PendingExport(staged, ExportReceipt(pending.receipt.zipSha256, emptyList()),
                pending.sizeBytes, recoveryOnly = true)
            verifyPendingArchive(recovery)
            verifyZip(staged)
            val marker = File(root, RECOVERY_MARKER)
            val temp = File(root, RECOVERY_MARKER + ".tmp")
            check(directChild(root, marker) && directChild(root, temp))
            try {
                FileOutputStream(temp).use { output ->
                    val json = JSONObject().put("version", 1).put("slot", slotName)
                        .put("archive", staged.name).put("sha256", recovery.receipt.zipSha256)
                        .put("sizeBytes", recovery.sizeBytes)
                    output.write(json.toString().toByteArray(Charsets.UTF_8))
                    output.fd.sync()
                }
                Files.move(temp.toPath(), marker.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } finally {
                if (temp.exists()) temp.delete()
            }
            check(loadRecoveryExport(directory) == recovery)
            if (previous != null) clearSlot(File(root, previous.slot))
        } catch (error: Exception) {
            throw ExportRecoveryUnconfirmed(RecoveryFailure.PUBLISH_FAILED, error)
        }
    }

    private fun verifyPendingArchive(pending: PendingExport) {
        val archive = pending.archive
        check(directChild(checkNotNull(archive.parentFile), archive) && archive.isFile &&
            pending.sizeBytes > 0L && archive.length() == pending.sizeBytes &&
            archive.inputStream().use(::sha256) == pending.receipt.zipSha256) { "待导出 ZIP 已失效或损坏" }
    }

    /** Verify before opening the destination; the stream owner always closes it on failure. */
    fun writePendingExport(pending: PendingExport, onCopied: (Long) -> Unit = {},
                           onFlushed: (OutputStream) -> Unit = {},
                           openOutput: () -> OutputStream): Long {
        verifyPendingArchive(pending)
        return openOutput().use { output ->
            val copied = pending.archive.inputStream().use { it.copyTo(output) }
            // Submitted bytes are known even if flush/close later fails; never equate them to readback.
            onCopied(copied)
            check(copied == pending.sizeBytes && copied > 0L) { "ZIP 实际复制字节数不一致" }
            output.flush()
            onFlushed(output)
            copied
        }
    }

    fun discardPendingExport(directory: File, expectedName: String) {
        if (pendingName(directory) != expectedName) return
        val archive = File(directory, expectedName)
        if (archive.exists()) check(archive.delete()) { "无法释放已结束的导出快照" }
        check(File(directory, PENDING_NAME).delete()) { "无法释放已结束的导出凭证" }
    }

    private fun digestAndSize(input: InputStream): Pair<String, Long> {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        var size = 0L
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            if (count > 0) {
                digest.update(buffer, 0, count)
                size += count
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) } to size
    }

    private fun sha256(input: InputStream): String = digestAndSize(input).first

    private fun fingerprint(file: File): String {
        check(!Files.isSymbolicLink(file.toPath())) { "导出源不能是符号链接" }
        if (file.isFile) return file.inputStream().use(::sha256)
        check(file.isDirectory) { "导出源已不存在" }
        val root = file.canonicalFile
        val digest = MessageDigest.getInstance("SHA-256")
        root.walkTopDown().onFail { _, error -> throw error }.toList()
            .sortedBy { it.relativeTo(root).invariantSeparatorsPath }.forEach { child ->
                check(!Files.isSymbolicLink(child.toPath())) { "导出源包含符号链接" }
                check(child.canonicalFile == root || child.canonicalPath.startsWith(root.path + File.separator)) { "导出源路径越界" }
                val relative = child.relativeTo(root).invariantSeparatorsPath
                val identity = if (child.isDirectory) "D" else {
                    check(child.isFile) { "导出源包含未知文件类型" }
                    "F:" + child.inputStream().use(::sha256)
                }
                digest.update("$relative\u0000$identity\u0000".toByteArray(Charsets.UTF_8))
            }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    private fun sourceSnapshot(file: File, id: String, kind: SourceKind): ExportSource =
        ExportSource(file, id, kind, fingerprint(file))

    private fun verifyZip(file: File) {
        ZipFile(file).use { zip ->
            check(zip.getEntry("EXPORT-MANIFEST.txt") != null) { "导出 ZIP 缺少清单" }
            val buffer = ByteArray(64 * 1024)
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (entry.isDirectory) continue
                CheckedInputStream(zip.getInputStream(entry), CRC32()).use { input ->
                    var size = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        size += count
                    }
                    check(size == entry.size && input.checksum.value == entry.crc) { "导出 ZIP 内容校验失败" }
                }
            }
        }
    }

    private fun directChild(root: File, file: File): Boolean =
        !Files.isSymbolicLink(file.toPath()) && file.canonicalFile.parentFile == root.canonicalFile

    private fun sampleIsSealed(root: File, source: ExportSource): Boolean =
        safeDiagnosticId(source.runId) && directChild(root, source.file) &&
            source.file.extension.equals("zip", true) &&
            !File(root, source.runId).exists() && !File(root, ".${source.runId}.active.json").exists()

    private fun isSealedOcrTest(root: File, directory: File, testId: String): Boolean {
        if (!safeDiagnosticId(testId) || !directChild(root, directory) || directory.name != testId) return false
        val manifestFile = File(directory, "manifest.json")
        if (!directChild(directory, manifestFile) || !manifestFile.isFile) return false
        val manifest = runCatching { JSONObject(manifestFile.readText(Charsets.UTF_8)) }.getOrNull()
            ?: return false
        if (manifest.optString("state") != "SEALED" || manifest.optString("testId") != testId) return false
        val listed = manifest.optJSONArray("files") ?: return false
        val allowed = setOf("input.png", "events.jsonl", "result.json", "performance.json", "recovery.json")
        val seen = linkedSetOf<String>()
        for (index in 0 until listed.length()) {
            val entry = listed.optJSONObject(index) ?: return false
            val path = entry.optString("path")
            if (path !in allowed || !seen.add(path)) return false
            val file = File(directory, path)
            if (!directChild(directory, file) || !file.isFile ||
                file.length() != entry.optLong("sizeBytes", -1L)) return false
            val digest = runCatching { file.inputStream().use(::sha256) }.getOrNull() ?: return false
            if (digest != entry.optString("sha256")) return false
        }
        val required = setOf("events.jsonl", "result.json", "performance.json", "recovery.json")
        if (!seen.containsAll(required)) return false
        val actual = directory.listFiles()?.filter(File::isFile)?.map(File::getName)?.toSet() ?: return false
        return actual == seen + "manifest.json"
    }

    /** Only a byte-identical reopened external ZIP authorizes destructive cleanup.
     * The history-owner lock serializes cleanup against retention.
     */
    fun cleanupAfterVerifiedExport(
        receipt: ExportReceipt,
        savedZip: InputStream,
        sampleRoot: File,
        diagnosticsRunsDirectory: File,
        expectedBytes: Long? = null,
        onReadback: (Long, String) -> Unit = { _, _ -> },
        finalDelivery: FinalDeliveryProbe,
        recoverySource: PendingExport,
        onVerified: () -> Unit = {},
        onRecoveryPublished: (Long) -> Unit = {},
        withSealedHistory: ((Set<String>) -> Unit) -> Unit
    ): CleanupResult {
        val (hash, size) = savedZip.use(::digestAndSize)
        onReadback(size, hash)
        if (size <= 0L || (expectedBytes != null && size != expectedBytes) || hash != receipt.zipSha256)
            throw ExportReadbackMismatch()
        verifyFinalDelivery(receipt, size, finalDelivery)
        onVerified()
        if (recoverySource.receipt != receipt || recoverySource.sizeBytes != size)
            throw ExportRecoveryUnconfirmed(RecoveryFailure.SNAPSHOT_INVALID)
        if (recoverySource.recoveryOnly) {
            check(receipt.sources.isEmpty())
            val directory = checkNotNull(recoverySource.archive.parentFile?.parentFile?.parentFile)
            check(loadRecoveryExport(directory) == recoverySource)
            return CleanupResult(0, 0, 0) // Replay never touches current sources or rotates the recovery slot.
        }
        publishRecovery(recoverySource)
        onRecoveryPublished(recoverySource.sizeBytes)
        var deleted = 0
        var retained = 0
        var failed = 0
        fun cleanup(source: ExportSource, eligible: () -> Boolean) {
            try {
                if (!source.file.exists()) return
                if (!eligible() || fingerprint(source.file) != source.fingerprint) { retained++; return }
                val removed = if (source.kind == SourceKind.SAMPLE) source.file.delete()
                    else source.file.deleteRecursively()
                if (removed || !source.file.exists()) deleted++ else failed++
            } catch (_: Exception) { failed++ }
        }
        withSealedHistory { excluded ->
            receipt.sources.filter { it.kind == SourceKind.SAMPLE }.forEach { source ->
                cleanup(source) { sampleIsSealed(sampleRoot, source) }
            }
            // An unreadable archive or unfinished directory with unknown ownership blocks
            // diagnostic deletion; unselected archives keep their diagnostic dependencies.
            val referenced = mutableSetOf<String>()
            var unknownReference = false
            val remaining = if (sampleRoot.exists()) sampleRoot.listFiles() else emptyArray()
            if (remaining == null) unknownReference = true
            remaining.orEmpty().forEach { file ->
                if (file.isFile && file.extension.equals("zip", true)) {
                    val archive = inspect(file)
                    if (archive == null || ("run.jsonl" !in archive.entryNames && "run_manifest.json" !in archive.entryNames)) {
                        unknownReference = true
                    } else archive.diagnosticRunId?.let(referenced::add)
                } else if (file.isDirectory) {
                    val metadata = runCatching { File(file, "run.jsonl").bufferedReader().use { it.readLine() } }.getOrNull()
                    val id = metadata?.let { jsonString(it, "diagnosticRunId") }
                    if (id == null) unknownReference = true else referenced.add(id)
                } else if (file.name.endsWith(".active.json") || file.name.endsWith(".active.json.tmp")) {
                    val id = file.name.removePrefix(".").substringBefore(".active.json")
                    if (!File(sampleRoot, id).isDirectory) unknownReference = true
                }
            }
            val historyRoot = File(diagnosticsRunsDirectory.parentFile, "incident_history")
            receipt.sources.filter { it.kind == SourceKind.OCR_TEST }.forEach { source ->
                val testRoot = File(diagnosticsRunsDirectory.parentFile, "ocr_tests")
                cleanup(source) {
                    !unknownReference && isSealedOcrTest(testRoot, source.file, source.runId)
                }
            }
            receipt.sources.filter { it.kind != SourceKind.SAMPLE && it.kind != SourceKind.OCR_TEST }.forEach { source ->
                val root = if (source.kind == SourceKind.DIAGNOSTIC) diagnosticsRunsDirectory else historyRoot
                val marker = if (source.kind == SourceKind.DIAGNOSTIC) "diagnostic_manifest.json" else "incident_retention.json"
                cleanup(source) {
                    val omittedEvidence = File(source.file, "events.jsonl.sealing").exists() ||
                        (File(source.file, "events.jsonl").isFile && File(source.file, "event_segments").exists())
                    !unknownReference && source.runId !in excluded && source.runId !in referenced &&
                        safeDiagnosticId(source.runId) && directChild(root, source.file) &&
                        source.file.name == source.runId && File(source.file, marker).isFile && !omittedEvidence
                }
            }
        }
        return CleanupResult(deleted, retained, failed)
    }

    /** Active marker files are maintained by the sample store until a verified ZIP is published. */
    fun listActiveRunIds(runsDirectory: File): Set<String> {
        if (!runsDirectory.isDirectory) return emptySet()
        return runsDirectory.listFiles()
            ?.asSequence()
            ?.filter { marker -> marker.isFile && marker.name.startsWith(".") && marker.name.endsWith(".active.json") }
            ?.map { marker -> marker.name.removePrefix(".").removeSuffix(".active.json") }
            ?.filter { runId ->
                runId.isNotBlank() && runId.length <= 120 &&
                    runId.matches(Regex("[A-Za-z0-9._-]+")) &&
                    // The owner marker is removed only after the verified ZIP is published
                    // and the source directory is removed. A ZIP file can exist while it is
                    // still being written or verified, so it does not make the run sealed.
                    File(runsDirectory, runId).isDirectory
            }
            ?.toSet()
            .orEmpty()
    }

    fun listArchives(runsDirectory: File): List<SessionSampleArchive> {
        if (!runsDirectory.isDirectory) return emptyList()
        return runsDirectory.listFiles()
            ?.asSequence()
            ?.filter { it.isFile && it.extension.equals("zip", ignoreCase = true) }
            ?.mapNotNull(::inspect)
            ?.sortedWith(compareByDescending<SessionSampleArchive> {
                it.finishedAtMillis ?: it.file.lastModified()
            }.thenByDescending { it.file.name })
            ?.toList()
            .orEmpty()
    }

    /** Lists only archives whose owner marker and source directory prove sealing has completed. */
    fun listSealedArchives(runsDirectory: File): List<SessionSampleArchive> {
        val activeRunIds = listActiveRunIds(runsDirectory)
        return listArchives(runsDirectory).filter { it.runId !in activeRunIds }
    }

    fun inspect(file: File): SessionSampleArchive? {
        if (!file.isFile || !file.extension.equals("zip", ignoreCase = true)) return null
        return runCatching {
            ZipFile(file).use { zip ->
                val entries = zip.entries().asSequence()
                    .filterNot { it.isDirectory }
                    .map { it.name }
                    .toList()
                val runLines = zip.getEntry("run.jsonl")?.let { entry ->
                    zip.getInputStream(entry).bufferedReader(Charsets.UTF_8).use { it.readLines() }
                }.orEmpty()
                val archiveManifestText = zip.getEntry("archive_manifest.json")?.let { entry ->
                    zip.getInputStream(entry).bufferedReader(Charsets.UTF_8).use { it.readText() }
                }.orEmpty()
                val runManifestText = zip.getEntry("run_manifest.json")?.let { entry ->
                    zip.getInputStream(entry).bufferedReader(Charsets.UTF_8).use { it.readText() }
                }.orEmpty()
                val recoveryText = zip.getEntry("run_recovery.json")?.let { entry ->
                    zip.getInputStream(entry).bufferedReader(Charsets.UTF_8).use { it.readText() }
                }.orEmpty()
                var runId = file.nameWithoutExtension
                var startedAt: Long? = null
                var finishedAt: Long? = null
                var sessionLists = 0
                var chatBatches = 0
                var diagnosticRunId: String? = null
                runLines.forEach { line ->
                    val event = jsonString(line, "event")
                    when (event) {
                        "run_started" -> {
                            runId = jsonString(line, "runId")?.takeIf(String::isNotBlank) ?: runId
                            diagnosticRunId = jsonString(line, "diagnosticRunId")?.takeIf(String::isNotBlank)
                            startedAt = jsonLong(line, "startedAt")
                        }
                        "run_finished" -> {
                            finishedAt = jsonLong(line, "finishedAt")
                            sessionLists = jsonInt(line, "sessionLists") ?: sessionLists
                            chatBatches = jsonInt(line, "chatBatches") ?: chatBatches
                        }
                        "run_recovered_after_process_restart" -> {
                            // Use recovery time only when the original run never wrote run_finished.
                            finishedAt = finishedAt ?: jsonLong(line, "recoveredAtEpochMs")
                        }
                    }
                }
                diagnosticRunId = diagnosticRunId
                    ?: jsonString(runManifestText, "diagnosticRunId")?.takeIf(String::isNotBlank)
                val nodeTreeCountFromManifest = jsonInt(runManifestText, "nodeTreeCaptureCount")
                val nodeTreeCountFromEntries = entries.count { name ->
                    name.matches(Regex("node_trees/page_\\d+\\.json"))
                }
                SessionSampleArchive(
                    file = file,
                    runId = runId,
                    startedAtMillis = startedAt,
                    finishedAtMillis = finishedAt,
                    sessionListCount = sessionLists,
                    chatBatchCount = chatBatches,
                    entryNames = entries,
                    archiveIntegrityStatus = jsonString(archiveManifestText, "integrityStatus"),
                    captureWarnings = jsonStringArray(archiveManifestText, "captureWarnings"),
                    recoveredAfterProcessRestart = recoveryText.contains("\"collectionResumed\": false") ||
                        recoveryText.contains("\"recoveryReason\""),
                    nodeTreeCaptureCount = maxOf(nodeTreeCountFromManifest ?: 0, nodeTreeCountFromEntries),
                    selectorDiagnosticCount = maxOf(
                        jsonInt(runManifestText, "selectorDiagnosticCount") ?: 0,
                        zip.getEntry("node_search.jsonl")?.let { entry ->
                            zip.getInputStream(entry).bufferedReader(Charsets.UTF_8).use { reader -> reader.lineSequence().count() }
                        } ?: 0
                    ),
                    diagnosticRunId = diagnosticRunId
                )
            }
        }.getOrNull()
    }

    /**
     * Exports sample archives and their paired diagnostic runs in one ZIP. Source archives and
     * diagnostic directories are read-only; every run keeps its own directory and original paths.
     */
    fun createExportBundle(
        archives: List<SessionSampleArchive>,
        diagnosticsRunsDirectory: File,
        destination: File,
        includeAllDiagnostics: Boolean = false,
        recentLogText: String? = null,
        withSealedHistory: ((Set<String>) -> Unit) -> Unit = { copy -> copy(emptySet()) }
    ): ExportReceipt {
        val exportedSources = ArrayList<ExportSource>()
        require(archives.isNotEmpty() || includeAllDiagnostics) { "至少需要选择一条已封存采集任务" }
        require(archives.all { it.file.isFile }) { "部分采集归档已不存在，请刷新列表" }
        destination.parentFile?.let { parent ->
            check(parent.isDirectory || parent.mkdirs()) { "无法创建运行诊断导出临时目录" }
        }
        if (destination.exists()) check(destination.delete()) { "无法覆盖临时导出文件" }

        try {
            ZipOutputStream(BufferedOutputStream(FileOutputStream(destination))).use { output ->
                val manifest = StringBuilder()
                    .append("Freedom 运行诊断与会话采集导出\n")
                    .append("导出时间：")
                    .append(SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date()))
                    .append("\n采集任务数量：").append(archives.size).append("\n\n")
                val usedSampleNames = linkedSetOf<String>()
                val sampleCounts = mutableListOf<Int>()
                archives.forEach { archive ->
                    val snapshot = sourceSnapshot(archive.file, archive.runId, SourceKind.SAMPLE)
                    check(sampleIsSealed(archive.file.parentFile, snapshot)) { "采集归档尚未完成封存" }
                    val baseName = safePathSegment(archive.runId)
                    var sampleName = baseName
                    var suffix = 2
                    while (!usedSampleNames.add(sampleName)) {
                        sampleName = "$baseName-$suffix"
                        suffix++
                    }
                    var sampleEntries = 0
                    ZipFile(archive.file).use { source ->
                        val entries = source.entries()
                        while (entries.hasMoreElements()) {
                            val entry = entries.nextElement()
                            if (entry.isDirectory) continue
                            val entryName = safeEntryPath(entry.name)
                            output.putNextEntry(ZipEntry("samples/$sampleName/$entryName").apply {
                                if (entry.time > 0L) time = entry.time
                            })
                            CheckedInputStream(source.getInputStream(entry), CRC32()).use { input ->
                                val size = input.copyTo(output)
                                check(size == entry.size && input.checksum.value == entry.crc) { "采集归档内容校验失败" }
                            }
                            output.closeEntry()
                            sampleEntries++
                        }
                    }
                    check(fingerprint(archive.file) == snapshot.fingerprint && sampleIsSealed(archive.file.parentFile, snapshot)) { "导出期间采集归档发生变化" }
                    exportedSources += snapshot
                    sampleCounts += sampleEntries
                }

                // The owner locks only diagnostic copying, never the potentially large sample ZIPs.
                withSealedHistory { excluded ->
                    val historyRoot = File(diagnosticsRunsDirectory.parentFile, "incident_history")
                    val linkedIds = archives.mapNotNull { it.diagnosticRunId?.takeIf(::safeDiagnosticId) }
                    val allIds = linkedSetOf<String>().apply {
                        addAll(linkedIds)
                        if (includeAllDiagnostics) {
                            addAll(diagnosticsRunsDirectory.listFiles().orEmpty().filter(File::isDirectory).map { it.name }.filter(::safeDiagnosticId).sorted())
                            addAll(historyRoot.listFiles().orEmpty().filter { it.isDirectory && File(it, "incident_retention.json").isFile }.map { it.name }.filter(::safeDiagnosticId).sorted())
                        }
                    }
                    val statuses = linkedMapOf<String, Pair<String, Boolean>>()
                    manifest.append("\n诊断历史范围：").append(if (includeAllDiagnostics) "全部已封存运行及独立异常历史" else "关联运行").append('\n')
                    fun copyAndRecord(directory: File, prefix: String, id: String, kind: SourceKind): Boolean {
                        val snapshot = sourceSnapshot(directory, id, kind)
                        val report = copyDiagnosticDirectory(output, directory, prefix)
                        check(fingerprint(directory) == snapshot.fingerprint) { "导出期间诊断历史发生变化" }
                        exportedSources += snapshot
                        return report
                    }
                    for (id in allIds) {
                        val primary = File(diagnosticsRunsDirectory, id)
                        val retained = File(historyRoot, id)
                        val primarySealed = id !in excluded &&
                            (File(primary, "diagnostic_manifest.json").isFile ||
                                (id in linkedIds && (File(primary, "diagnostic_report.json").isFile || File(primary, "diagnostic_report.txt").isFile)))
                        val retainedSealed = File(retained, "incident_retention.json").isFile
                        var reportIncluded = false
                        val status = when {
                            primarySealed && isContainedDirectory(diagnosticsRunsDirectory, primary) -> {
                                reportIncluded = copyAndRecord(primary, "diagnostics/$id", id, SourceKind.DIAGNOSTIC)
                                // A partial failed normal-history deletion must not hide the
                                // independently retained incident files. Verified identical copies
                                // are not exported twice.
                                val retainedSeparately = retainedSealed && isContainedDirectory(historyRoot, retained) &&
                                    !retainedEvidenceMatches(primary, retained)
                                if (retainedSeparately) {
                                    copyAndRecord(retained, "incident_history/$id", id, SourceKind.RETAINED_INCIDENT)
                                } else if (retainedSealed && isContainedDirectory(historyRoot, retained)) {
                                    val snapshot = sourceSnapshot(retained, id, SourceKind.RETAINED_INCIDENT)
                                    val paths = retained.walkTopDown().filter(File::isFile)
                                        .map { it.relativeTo(retained).invariantSeparatorsPath }.toList()
                                    if (paths.any { it.startsWith("incidents/") } &&
                                        paths.all { it.startsWith("incidents/") || it == "diagnostic_manifest.json" || it == "incident_retention.json" } &&
                                        retainedEvidenceMatches(primary, retained) && fingerprint(retained) == snapshot.fingerprint) {
                                        exportedSources += snapshot
                                    }
                                }
                                val primaryStatus = if (reportIncluded) "诊断报告及运行记录已打包" else "诊断记录已打包，TXT 报告不存在"
                                if (retainedSeparately) "$primaryStatus；独立异常副本存在差异，已另行保留" else primaryStatus
                            }
                            retainedSealed && isContainedDirectory(historyRoot, retained) -> {
                                copyAndRecord(retained, "diagnostics/$id", id, SourceKind.RETAINED_INCIDENT)
                                "普通运行历史已淘汰或不可用；独立异常证据已打包"
                            }
                            id in excluded -> "运行尚未封存，本次未打包"
                            else -> "未找到已封存的诊断运行目录"
                        }
                        statuses[id] = status to reportIncluded
                        manifest.append("诊断运行=").append(id).append(" | ").append(status).append('\n')
                    }
                    val ocrTestRoot = File(diagnosticsRunsDirectory.parentFile, "ocr_tests")
                    val ocrTestDirectories = if (includeAllDiagnostics) ocrTestRoot.listFiles()
                        ?.filter { it.isDirectory && !it.name.startsWith(".") }
                        ?.sortedBy { it.name }.orEmpty() else emptyList()
                    val sealedOcrTests = ocrTestDirectories.filter { directory ->
                        val testManifest = File(directory, "manifest.json")
                        directChild(ocrTestRoot, directory) && directChild(directory, testManifest) &&
                            runCatching {
                                JSONObject(testManifest.readText(Charsets.UTF_8)).optString("state") == "SEALED"
                            }.getOrDefault(false)
                    }
                    val invalidSealedOcrTests = sealedOcrTests.filterNot { directory ->
                        isSealedOcrTest(ocrTestRoot, directory, directory.name)
                    }
                    check(invalidSealedOcrTests.isEmpty()) {
                        "OCR 专项测试封存清单或文件哈希校验失败：${invalidSealedOcrTests.joinToString { it.name }}"
                    }
                    manifest.append("独立 OCR 测试事务：").append(sealedOcrTests.size)
                        .append(" 条已封存；").append(ocrTestDirectories.size - sealedOcrTests.size)
                        .append(" 条活动或未封存事务未打包\n")
                    for (directory in sealedOcrTests) {
                        val id = directory.name
                        val snapshot = sourceSnapshot(directory, id, SourceKind.OCR_TEST)
                        check(isSealedOcrTest(ocrTestRoot, directory, id)) { "OCR 专项测试尚未完整封存" }
                        copyDiagnosticDirectory(output, directory, "ocr_tests/$id")
                        check(fingerprint(directory) == snapshot.fingerprint &&
                            isSealedOcrTest(ocrTestRoot, directory, id)) { "导出期间 OCR 测试证据发生变化" }
                        exportedSources += snapshot
                        manifest.append("OCR 测试=").append(id)
                            .append(" | 状态=").append(JSONObject(File(directory, "manifest.json").readText(Charsets.UTF_8))
                                .optString("outcome", "UNKNOWN"))
                            .append(" | 文件已校验\n")
                    }
                    archives.forEachIndexed { index, archive ->
                        val id = archive.diagnosticRunId?.takeIf(::safeDiagnosticId)
                        val (status, report) = id?.let { statuses[it] } ?: ("未关联诊断运行 ID" to false)
                        manifest.append(index + 1).append(". 采集运行=").append(archive.runId)
                            .append(" | 诊断运行=").append(id ?: "无")
                            .append(" | 采集文件=").append(sampleCounts[index])
                            .append(" | 诊断状态=").append(status)
                            .append(" | 报告已包含=").append(if (report) "是" else "否").append('\n')
                    }
                }
                // Readable UI projection is generated only on demand, not persisted by a second writer.
                recentLogText?.let { text ->
                    output.putNextEntry(ZipEntry("recent-display.txt"))
                    output.write(text.toByteArray(Charsets.UTF_8))
                    output.closeEntry()
                    manifest.append("\nrecent-display.txt 为最近展示记录，不是完整诊断事件；运行中的诊断目录不参与封存导出。\n")
                }
                output.putNextEntry(ZipEntry("EXPORT-MANIFEST.txt"))
                output.write(manifest.toString().toByteArray(Charsets.UTF_8))
                output.closeEntry()
            }
            check(destination.isFile && destination.length() > 0L) { "运行诊断与采集 ZIP 生成失败" }
            verifyZip(destination)
            return ExportReceipt(destination.inputStream().use(::sha256), exportedSources.toList())
        } catch (error: Exception) {
            runCatching { destination.delete() }
            throw error
        }
    }

    private fun safeDiagnosticId(id: String): Boolean =
        id.matches(Regex("[A-Za-z0-9._-]{1,120}")) && id != "." && id != ".." && !id.startsWith(".")

    private fun isContainedDirectory(root: File, directory: File): Boolean =
        directory.isDirectory && directory.canonicalFile.path.startsWith(root.canonicalPath + File.separator)

    private fun copyDiagnosticDirectory(output: ZipOutputStream, directory: File, prefix: String): Boolean {
        val canonicalRoot = directory.canonicalFile
        var reportIncluded = false
        val canonicalEventsExist = File(canonicalRoot, "events.jsonl").isFile
        canonicalRoot.walkTopDown().filter(File::isFile)
            .filterNot { file ->
                val relative = file.relativeTo(canonicalRoot).invariantSeparatorsPath
                relative == "events.jsonl.sealing" ||
                    (canonicalEventsExist && relative.startsWith("event_segments/"))
            }
            .sortedBy { it.relativeTo(canonicalRoot).invariantSeparatorsPath }
            .forEach { file ->
                check(file.canonicalPath.startsWith(canonicalRoot.path + File.separator)) { "诊断文件路径越界" }
                val relative = safeEntryPath(file.relativeTo(canonicalRoot).invariantSeparatorsPath)
                output.putNextEntry(ZipEntry("$prefix/$relative").apply { time = file.lastModified() })
                file.inputStream().use { it.copyTo(output) }
                output.closeEntry()
                if (relative == "diagnostic_report.txt") reportIncluded = true
            }
        return reportIncluded
    }

    private fun retainedEvidenceMatches(primary: File, retained: File): Boolean =
        retained.walkTopDown().filter(File::isFile)
            .filter { it.relativeTo(retained).invariantSeparatorsPath.startsWith("incidents/") }
            .all { file ->
                val original = File(primary, file.relativeTo(retained).invariantSeparatorsPath)
                file.canonicalPath.startsWith(retained.canonicalPath + File.separator) &&
                    original.isFile && original.canonicalPath.startsWith(primary.canonicalPath + File.separator) &&
                    original.length() == file.length() && original.readBytes().contentEquals(file.readBytes())
            }

    private fun jsonString(line: String, key: String): String? {
        val match = Regex("\\\"${Regex.escape(key)}\\\"\\s*:\\s*\\\"([^\\\"]*)\\\"").find(line)
        return match?.groupValues?.getOrNull(1)
    }

    private fun jsonLong(line: String, key: String): Long? =
        Regex("\\\"${Regex.escape(key)}\\\"\\s*:\\s*(-?\\d+)").find(line)
            ?.groupValues?.getOrNull(1)?.toLongOrNull()

    private fun jsonInt(line: String, key: String): Int? = jsonLong(line, key)?.toInt()

    private fun jsonStringArray(json: String, key: String): List<String> {
        val body = Regex("\\\"${Regex.escape(key)}\\\"\\s*:\\s*\\[(.*?)\\]", setOf(RegexOption.DOT_MATCHES_ALL))
            .find(json)?.groupValues?.getOrNull(1).orEmpty()
        return Regex("\"((?:\\\\.|[^\"\\\\])*)\"")
            .findAll(body)
            .map { it.groupValues[1].replace("\\\"", "\"").replace("\\\\", "\\") }
            .toList()
    }

    private fun safePathSegment(value: String): String {
        val sanitized = value.replace(Regex("[^A-Za-z0-9._-]"), "_").take(100)
        return sanitized.takeUnless { it.isBlank() || it == "." || it == ".." } ?: "run"
    }

    private fun safeEntryPath(value: String): String {
        val normalized = value.replace('\\', '/')
        require(!normalized.startsWith('/')) { "采集归档包含非法绝对路径" }
        val segments = normalized.split('/')
        require(segments.none { it == ".." || it.isBlank() }) { "采集归档包含非法相对路径" }
        return normalized
    }
}
