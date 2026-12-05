package com.freedom.data.database

import com.freedom.features.aireply.ai.ReplyTaskRecord
import com.freedom.features.aireply.ai.ReplyTaskRepository
import com.freedom.features.aireply.ai.ReplyTaskStatus
import com.freedom.features.aireply.ai.ReplyTaskStatusTransitions
import java.io.File
import java.nio.channels.FileChannel
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import java.security.MessageDigest
import java.util.Base64

/** Durable request ledger with cross-process locking and atomic replacement writes. */
internal class LocalReplyTaskRepository(
    private val file: File,
    private val cipher: ConversationStoreCipher = AndroidKeystoreConversationStoreCipher(
        "freedom_reply_task_store_aes_gcm_v1", STORE_HEADER
    ),
    private val nowMillis: () -> Long = System::currentTimeMillis
) : ReplyTaskRepository {
    private val processLock = Any()
    private val lockFile: File get() = File(file.parentFile, "${file.name}.lock")

    override fun find(requestKey: String): ReplyTaskRecord? = withFileLock {
        val records = readRecords()
        val key = hash(requestKey)
        val record = records[key] ?: return@withFileLock null
        if (record.status == ReplyTaskStatus.REQUESTED &&
            nowMillis() - record.updatedAtMillis >= REQUEST_TIMEOUT_MILLIS
        ) {
            val recovered = record.copy(status = ReplyTaskStatus.UNKNOWN, updatedAtMillis = nowMillis())
            records[key] = recovered
            writeRecords(records)
            recovered
        } else record
    }

    override fun save(record: ReplyTaskRecord) = withFileLock {
        val records = readRecords()
        val key = hash(record.requestKey)
        if (records[key] == record) return@withFileLock
        records[key] = record
        writeRecords(records)
    }

    override fun tryClaim(record: ReplyTaskRecord, requestTimeoutMillis: Long): Boolean = withFileLock {
        require(record.status == ReplyTaskStatus.REQUESTED) { "Only REQUESTED tasks can be claimed" }
        require(requestTimeoutMillis > 0L)
        val records = readRecords()
        val key = hash(record.requestKey)
        val existing = records[key]
        if (existing != null) {
            if (existing.status == ReplyTaskStatus.FAILED_RETRYABLE) {
                records[key] = record
                writeRecords(records)
                return@withFileLock true
            }
            val stale = existing.status == ReplyTaskStatus.REQUESTED &&
                nowMillis() - existing.updatedAtMillis >= requestTimeoutMillis
            if (stale) {
                records[key] = existing.copy(status = ReplyTaskStatus.UNKNOWN, updatedAtMillis = nowMillis())
                writeRecords(records)
            }
            return@withFileLock false
        }
        records[key] = record
        writeRecords(records)
        true
    }

    override fun updateStatus(
        requestKey: String,
        requestId: String,
        status: ReplyTaskStatus,
        updatedAtMillis: Long
    ): Boolean = withFileLock {
        val records = readRecords()
        val key = hash(requestKey)
        val existing = records[key] ?: return@withFileLock false
        if (existing.requestId != requestId) return@withFileLock false
        if (!ReplyTaskStatusTransitions.isAllowed(existing.status, status)) return@withFileLock false
        val updated = existing.copy(status = status, updatedAtMillis = updatedAtMillis)
        if (existing == updated) return@withFileLock true
        records[key] = updated
        writeRecords(records)
        true
    }

    override fun updateStatusAndReadBack(
        expected: ReplyTaskRecord,
        status: ReplyTaskStatus,
        updatedAtMillis: Long
    ): Boolean = withFileLock {
        val records = readRecords()
        val key = hash(expected.requestKey)
        val existing = records[key] ?: return@withFileLock false
        if (existing != expected || !ReplyTaskStatusTransitions.isAllowed(existing.status, status))
            return@withFileLock false
        val updated = existing.copy(status = status, updatedAtMillis = updatedAtMillis)
        if (updated == existing) return@withFileLock true
        records[key] = updated
        writeRecords(records)
        readRecords()[key] == updated
    }

    private fun <T> withFileLock(block: () -> T): T = synchronized(processLock) {
        val channel = ledgerOperation("LOCK") {
            Files.createDirectories(file.absoluteFile.toPath().parent)
            FileChannel.open(lockFile.toPath(), StandardOpenOption.CREATE, StandardOpenOption.WRITE)
        }
        channel.use {
            ledgerOperation("LOCK") { channel.lock() }.use { block() }
        }
    }

    private fun readRecords(): LinkedHashMap<String, ReplyTaskRecord> =
        readReplyLedgerSnapshot(file, STORE_HEADER, cipher, ::parseRecords)

    private fun parseRecords(lines: List<String>): LinkedHashMap<String, ReplyTaskRecord> {
        val result = LinkedHashMap<String, ReplyTaskRecord>()
        lines.forEach { line ->
            try {
                val fields = line.split('\t')
                check(fields.size in setOf(LEGACY_FIELD_COUNT, PRE_ORIGIN_FIELD_COUNT, FIELD_COUNT)) { "REPLY_TASK_STORE_RECORD_INVALID" }
                val record = ReplyTaskRecord(
                    requestKey = unpack(fields[1]),
                    conversationKey = unpack(fields[2]),
                    logicalMessageId = unpack(fields[3]),
                    contentRevision = unpack(fields[4]),
                    status = ReplyTaskStatus.valueOf(fields[5]),
                    requestId = unpack(fields[6]),
                    updatedAtMillis = fields[7].toLong(),
                    userId = if (fields.size >= PRE_ORIGIN_FIELD_COUNT) unpack(fields[8]) else "",
                    contentHash = if (fields.size >= PRE_ORIGIN_FIELD_COUNT) unpack(fields[9]) else "",
                    createdAtMillis = if (fields.size >= PRE_ORIGIN_FIELD_COUNT) fields[10].toLong() else fields[7].toLong(),
                    cooldownUntilMillis = if (fields.size >= PRE_ORIGIN_FIELD_COUNT) fields[11].toLong() else 0L,
                    resultCode = if (fields.size >= PRE_ORIGIN_FIELD_COUNT) unpack(fields[12]) else "",
                    originTaskId = if (fields.size == FIELD_COUNT) unpack(fields[13]) else "",
                    greetingSourceHash = if (fields.size == FIELD_COUNT) unpack(fields[14]) else ""
                )
                check(fields[0] == hash(record.requestKey)) { "REPLY_TASK_STORE_KEY_INVALID" }
                check(result.put(fields[0], record) == null) { "REPLY_TASK_STORE_DUPLICATE_RECORD" }
            } catch (failure: Exception) {
                throw IllegalStateException("REPLY_TASK_STORE_RECORD_INVALID:" + failure.javaClass.simpleName)
            }
        }
        return result
    }

    private fun writeRecords(records: Map<String, ReplyTaskRecord>) {
        val content = records.map { (key, value) ->
            listOf(
                key, pack(value.requestKey), pack(value.conversationKey), pack(value.logicalMessageId),
                pack(value.contentRevision), value.status.name, pack(value.requestId),
                value.updatedAtMillis.toString(), pack(value.userId), pack(value.contentHash),
                value.createdAtMillis.toString(), value.cooldownUntilMillis.toString(), pack(value.resultCode),
                pack(value.originTaskId), pack(value.greetingSourceHash)
            ).joinToString("\t")
        }.joinToString("\n")
        writeReplyLedgerSnapshot(file, STORE_HEADER, cipher, content.toByteArray(StandardCharsets.UTF_8))
    }

    private fun pack(value: String): String = Base64.getUrlEncoder()
        .encodeToString(value.toByteArray(StandardCharsets.UTF_8))

    private fun unpack(value: String): String =
        Base64.getUrlDecoder().decode(value).decodeToString(throwOnInvalidSequence = true)

    private fun hash(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(StandardCharsets.UTF_8))
        .joinToString("") { "%02x".format(it) }

    private companion object {
        const val STORE_HEADER = "#FREEDOM_REPLY_TASK_STORE\t1\tAES/GCM/NoPadding"
        const val LEGACY_FIELD_COUNT = 8
        const val PRE_ORIGIN_FIELD_COUNT = 13
        const val FIELD_COUNT = 15
        const val REQUEST_TIMEOUT_MILLIS = 120_000L
    }
}
