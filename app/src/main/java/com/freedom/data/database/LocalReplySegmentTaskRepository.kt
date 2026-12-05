package com.freedom.data.database

import com.freedom.features.aireply.ai.ReplySegmentTaskRecord
import com.freedom.features.aireply.ai.ReplySegmentTaskRepository
import com.freedom.features.aireply.ai.ReplySegmentTaskTransitions
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.Base64

/** Durable segment ledger kept separate from the existing whole-request ledger. */
internal class LocalReplySegmentTaskRepository(
    private val file: File,
    private val cipher: ConversationStoreCipher = AndroidKeystoreConversationStoreCipher(
        "freedom_reply_segment_store_aes_gcm_v1", STORE_HEADER
    )
) : ReplySegmentTaskRepository {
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

    override fun saveAllIfAbsentAndReadBack(
        recordsToSave: List<ReplySegmentTaskRecord>
    ): List<ReplySegmentTaskRecord>? = synchronized(lock) {
        if (recordsToSave.isEmpty()) return@synchronized emptyList()
        val requestId = recordsToSave.first().requestId
        if (requestId.isBlank() || recordsToSave.any { it.requestId != requestId }) return@synchronized null
        val original = read()
        val records = LinkedHashMap(original)
        if (recordsToSave.map { it.taskId }.toSet().size != recordsToSave.size)
            return@synchronized null
        if (recordsToSave.any { expected ->
                records[expected.taskId]?.let { existing ->
                    existing.requestId != requestId || existing != expected
                } == true
            }
        ) return@synchronized null
        recordsToSave.forEach { expected ->
            val existing = records[expected.taskId]
            if (existing == null) records[expected.taskId] = expected
        }
        val changed = records.size != original.size
        if (changed) write(records)
        val readback = read().values.filter { it.requestId == requestId }.sortedBy { it.segmentIndex }
        readback.takeIf { saved ->
            saved.size == recordsToSave.size && saved.zip(recordsToSave).all { (actual, expected) ->
                actual == expected
            }
        }
    }

    override fun update(record: ReplySegmentTaskRecord): Boolean = synchronized(lock) {
        val records = read(); val previous = records[record.taskId] ?: return false
        // A state update may add send evidence, but cannot rebind the durable segment identity.
        if (previous.requestId != record.requestId || previous.conversationKey != record.conversationKey ||
            previous.segmentIndex != record.segmentIndex || previous.segmentCount != record.segmentCount ||
            previous.segmentContentHash != record.segmentContentHash || previous.segmentContent != record.segmentContent ||
            previous.createdAt != record.createdAt ||
            !ReplySegmentTaskTransitions.isAllowed(previous.status, record.status)) return false
        // A confirmed send is immutable; an exact retry is a successful no-op.
        if (previous.status == com.freedom.features.aireply.ai.ReplySegmentTaskStatus.SENT) return previous == record
        if (previous == record) return true
        records[record.taskId] = record; write(records); true
    }

    override fun updateAndReadBack(
        expected: ReplySegmentTaskRecord,
        updated: ReplySegmentTaskRecord
    ): Boolean = synchronized(lock) {
        val records = read()
        val previous = records[expected.taskId] ?: return@synchronized false
        if (previous != expected || updated.taskId != expected.taskId ||
            previous.requestId != updated.requestId || previous.conversationKey != updated.conversationKey ||
            previous.segmentIndex != updated.segmentIndex || previous.segmentCount != updated.segmentCount ||
            previous.segmentContentHash != updated.segmentContentHash || previous.segmentContent != updated.segmentContent ||
            previous.createdAt != updated.createdAt ||
            !ReplySegmentTaskTransitions.isAllowed(previous.status, updated.status)
        ) return@synchronized false
        if (previous.status == com.freedom.features.aireply.ai.ReplySegmentTaskStatus.SENT)
            return@synchronized previous == updated
        if (previous == updated) return@synchronized true
        records[updated.taskId] = updated
        write(records)
        read()[updated.taskId] == updated
    }

    private fun read(): LinkedHashMap<String, ReplySegmentTaskRecord> =
        readReplyLedgerSnapshot(file, STORE_HEADER, cipher, ::parseRecords)

    private fun parseRecords(lines: List<String>): LinkedHashMap<String, ReplySegmentTaskRecord> {
        val result = LinkedHashMap<String, ReplySegmentTaskRecord>()
        lines.forEach { line ->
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
        val content = records.values.joinToString("\n") { r ->
            listOf(pack(r.taskId), pack(r.requestId), pack(r.conversationKey), r.segmentIndex, r.segmentCount,
                r.segmentContentHash, r.status.name, r.createdAt, r.sentAt ?: "", pack(r.confirmationId.orEmpty()), pack(r.segmentContent),
                r.sendAttemptStartedAt ?: "", pack(r.sendWindowSessionKey.orEmpty()), r.sendChatTitleHash.orEmpty(),
                pack(r.preSendOutgoingKeyHashes.sorted().joinToString("\n")), pack(r.sendRequestKey.orEmpty()), "v3").joinToString("\t")
        }
        writeReplyLedgerSnapshot(file, STORE_HEADER, cipher, content.toByteArray(StandardCharsets.UTF_8))
    }

    private fun pack(value: String) = Base64.getUrlEncoder().encodeToString(value.toByteArray(StandardCharsets.UTF_8))
    private fun unpack(value: String) =
        Base64.getUrlDecoder().decode(value).decodeToString(throwOnInvalidSequence = true)

    private companion object {
        const val STORE_HEADER = "#FREEDOM_REPLY_SEGMENT_STORE\t1\tAES/GCM/NoPadding"
    }
}
