package com.freedom.data.database

import com.freedom.features.aireply.ai.ReplySegmentTaskRecord
import com.freedom.features.aireply.ai.ReplySegmentTaskRepository
import com.freedom.features.aireply.ai.ReplySegmentTaskTransitions
import java.io.File
import java.nio.channels.FileChannel
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.util.Base64

/** Durable segment ledger kept separate from the existing whole-request ledger. */
internal class LocalReplySegmentTaskRepository(private val file: File) : ReplySegmentTaskRepository {
    private val lock = Any()

    override fun find(taskId: String): ReplySegmentTaskRecord? = synchronized(lock) { read()[taskId] }

    override fun findByRequest(requestId: String): List<ReplySegmentTaskRecord> = synchronized(lock) {
        read().values.filter { it.requestId == requestId }.sortedBy { it.segmentIndex }
    }
    override fun findByConversation(conversationKey: String): List<ReplySegmentTaskRecord> = synchronized(lock) {
        read().values.filter { it.conversationKey == conversationKey }.sortedBy { it.segmentIndex }
    }

    override fun save(record: ReplySegmentTaskRecord) = synchronized(lock) {
        val records = read(); require(record.taskId !in records) { "Duplicate segment task" }
        records[record.taskId] = record; write(records)
    }

    override fun update(record: ReplySegmentTaskRecord): Boolean = synchronized(lock) {
        val records = read(); val previous = records[record.taskId] ?: return false
        if (previous.requestId != record.requestId || !ReplySegmentTaskTransitions.isAllowed(previous.status, record.status)) return false
        records[record.taskId] = record; write(records); true
    }

    private fun read(): LinkedHashMap<String, ReplySegmentTaskRecord> {
        val result = LinkedHashMap<String, ReplySegmentTaskRecord>()
        if (!file.exists()) return result
        check(file.isFile) { "REPLY_SEGMENT_STORE_NOT_REGULAR_FILE" }
        file.forEachLine { line ->
            try {
                val f = line.split('\t')
                check(f.size in setOf(11, 12, 17)) { "REPLY_SEGMENT_STORE_RECORD_INVALID" }
                val record = ReplySegmentTaskRecord(
                    taskId = unpack(f[0]), requestId = unpack(f[1]), conversationKey = unpack(f[2]),
                    segmentIndex = f[3].toInt(), segmentCount = f[4].toInt(), segmentContentHash = f[5],
                    status = com.freedom.features.aireply.ai.ReplySegmentTaskStatus.valueOf(f[6]), segmentContent = if (f.size >= 12) unpack(f[10]) else "",
                    createdAt = f[7].toLong(), sentAt = f[8].takeIf(String::isNotBlank)?.toLong(), confirmationId = unpack(f[9]).ifBlank { null },
                    sendAttemptStartedAt = if (f.size == 17) f[11].takeIf(String::isNotBlank)?.toLong() else null,
                    sendWindowSessionKey = if (f.size == 17) unpack(f[12]).ifBlank { null } else null,
                    sendChatTitleHash = if (f.size == 17) f[13].ifBlank { null } else null,
                    preSendOutgoingKeyHashes = if (f.size == 17) unpack(f[14]).split('\n').filter(String::isNotBlank).toSet() else emptySet(),
                    sendRequestKey = if (f.size == 17) unpack(f[15]).ifBlank { null } else null
                )
                check(result.put(record.taskId, record) == null) { "REPLY_SEGMENT_STORE_DUPLICATE_RECORD" }
            } catch (failure: Exception) {
                throw IllegalStateException("REPLY_SEGMENT_STORE_RECORD_INVALID:" + failure.javaClass.simpleName)
            }
        }
        return result
    }

    private fun write(records: Map<String, ReplySegmentTaskRecord>) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, "${file.name}.tmp")
        try {
            tmp.writeText(records.values.joinToString("\n") { r ->
                listOf(pack(r.taskId), pack(r.requestId), pack(r.conversationKey), r.segmentIndex, r.segmentCount,
                    r.segmentContentHash, r.status.name, r.createdAt, r.sentAt ?: "", pack(r.confirmationId.orEmpty()), pack(r.segmentContent),
                    r.sendAttemptStartedAt ?: "", pack(r.sendWindowSessionKey.orEmpty()), r.sendChatTitleHash.orEmpty(),
                    pack(r.preSendOutgoingKeyHashes.sorted().joinToString("\n")), pack(r.sendRequestKey.orEmpty()), "v3").joinToString("\t")
            }, StandardCharsets.UTF_8)
            FileChannel.open(tmp.toPath(), StandardOpenOption.WRITE).use { it.force(true) }
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } finally {
            tmp.delete()
        }
    }

    private fun pack(value: String) = Base64.getUrlEncoder().encodeToString(value.toByteArray(StandardCharsets.UTF_8))
    private fun unpack(value: String) = String(Base64.getUrlDecoder().decode(value), StandardCharsets.UTF_8)
}
