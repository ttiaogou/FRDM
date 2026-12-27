package com.freedom.conversation.api

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import net.zetetic.database.sqlcipher.SQLiteDatabase

/** Main business consumes visit data, not reply task state or dispatch receipts. */
interface ConversationVisits {
    fun pendingVisits(
        owner: String,
        platform: String
    ): List<VisitCheckpoint>

    fun rememberVisit(visit: VisitCheckpoint): VisitCheckpoint

    fun bindVisit(
        visit: VisitCheckpoint,
        contactId: String
    ): VisitCheckpoint

    fun clearVisit(visit: VisitCheckpoint): Boolean


}

/** Message transaction owns reply and receipt operations, not list traversal checkpoints. */
interface ConversationReplies {
    /** Preserve observed appended facts without declaring a cross-session identity match. */
    fun recordAppended(scope: ConversationScope, evidence: List<MessageEvidence>)

    fun enqueue(scope: ConversationScope, taskId: String, evidence: List<MessageEvidence>, current: List<MessageEvidence>, visitId: String = taskId): Pair<ReplyTask, List<ContextMessage>>

    fun taskContext(scope: ConversationScope, taskId: String): List<ContextMessage>

    fun replyFacts(scope: ConversationScope, taskId: String): ReplyTask?

    fun unresolvedVisitReply(scope: ConversationScope, visitId: String): ReplyTask?

    fun prepare(
        scope: ConversationScope,
        taskId: String,
        segments: List<String>,
        generation: ReplyTask.Generation? = null
    ): ReplyTask

    fun rejectGeneration(
        scope: ConversationScope,
        taskId: String,
        generation: ReplyTask.Generation,
        rejectedTargetIds: List<String>
    ): ReplyTask

    fun recordSent(scope: ConversationScope, taskId: String, index: Int, dispatchId: String)

    fun recordSendUnknown(scope: ConversationScope, taskId: String, index: Int, dispatchId: String)

    fun recordNotSent(scope: ConversationScope, taskId: String, index: Int, dispatchId: String)

}

/** Passive, contact-scoped data used only by the direct conversation parent.
 * It never decides thresholds, page actions, recovery scheduling or operation authority. */
interface PrivateReplyFollowUps {
    data class Progress(
        val count: Int = 0,
        val imageSent: Boolean = false,
        val interceptionEnabled: Boolean = false,
        val imageAttempt: String? = null
    )

    fun privateReplyProgress(scope: ConversationScope): Progress
    fun savePrivateImageEvidence(scope: ConversationScope, checkpoint: String): Boolean
    fun clearPrivateImageEvidence(scope: ConversationScope, checkpoint: String): Boolean
    fun completePrivateFollowUp(scope: ConversationScope, image: Boolean, checkpoint: String? = null): Boolean
}

/** Process-owned data boundary. Incremental persistence is supplied by subsequent RT01 units. */
class ConversationData private constructor(private val context: Context) :
    ConversationVisits, ConversationReplies, PrivateReplyFollowUps {
    companion object {
        private var processOwner: ConversationData? = null

        @Synchronized
        fun forProcess(context: Context): ConversationData =
            processOwner ?: ConversationData(context.applicationContext).also { processOwner = it }
    }

    private val database: SQLiteDatabase by lazy { openDatabase(context) }

    private fun openDatabase(context: Context): SQLiteDatabase {
        System.loadLibrary("sqlcipher")
        val file = File(context.noBackupFilesDir, "conversation.db")
        val wrapped = AtomicFile(File(context.noBackupFilesDir, "conversation.db.key"))
        val alias = "freedom.conversation.database"
        val aad = "com.freedom.conversation/database-key/v1".toByteArray(Charsets.UTF_8)
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = file.exists()
        val keyExists = wrapped.baseFile.exists() || File(wrapped.baseFile.path + ".bak").exists()
        val key = if (existing || keyExists) {
            check(existing && keyExists) { "Incomplete conversation database/key pair" }
            val envelope = wrapped.readFully()
            check(envelope.size == 61 && envelope[0] == 1.toByte()) { "Invalid database key envelope" }
            val secret = store.getKey(alias, null) as? SecretKey
                ?: error("Missing conversation database wrapping key")
            Cipher.getInstance("AES/GCM/NoPadding").run {
                init(Cipher.DECRYPT_MODE, secret, GCMParameterSpec(128, envelope, 1, 12))
                updateAAD(aad)
                doFinal(envelope, 13, 48)
            }
        } else {
            check(!store.containsAlias(alias) &&
                !File(wrapped.baseFile.path + ".new").exists() &&
                !File(file.path + "-wal").exists() &&
                !File(file.path + "-shm").exists() &&
                !File(file.path + "-journal").exists()) { "Incomplete conversation database initialization" }
            val secret = KeyGenerator.getInstance("AES", "AndroidKeyStore").run {
                init(KeyGenParameterSpec.Builder(alias,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setRandomizedEncryptionRequired(true).build())
                generateKey()
            }
            val fresh = ByteArray(32).also { SecureRandom().nextBytes(it) }
            try {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.ENCRYPT_MODE, secret)
                cipher.updateAAD(aad)
                val encrypted = cipher.doFinal(fresh)
                check(cipher.iv.size == 12 && encrypted.size == 48)
                val envelope = byteArrayOf(1) + cipher.iv + encrypted
                val output = wrapped.startWrite()
                try {
                    output.write(envelope)
                    wrapped.finishWrite(output)
                } catch (failure: Exception) {
                    wrapped.failWrite(output)
                    throw failure
                }
                check(wrapped.readFully().contentEquals(envelope)) { "Database key persistence failed" }
                fresh
            } catch (failure: Throwable) {
                fresh.fill(0)
                throw failure
            }
        }
        try {
            val flags = SQLiteDatabase.OPEN_READWRITE or
                (if (existing) 0 else SQLiteDatabase.CREATE_IF_NECESSARY)
            val db = SQLiteDatabase.openDatabase(file.absolutePath, key, null, flags,
                { throw IllegalStateException("Conversation database corruption") }, null)
            try {
                db.rawQuery("SELECT count(*) FROM sqlite_master", emptyArray<String>()).use {
                    check(it.moveToFirst())
                }
                check(db.enableWriteAheadLogging())
                db.execSQL("PRAGMA synchronous=FULL")
                db.setForeignKeyConstraintsEnabled(true)
                return db
            } catch (failure: Throwable) {
                db.close()
                throw failure
            }
        } finally {
            key.fill(0)
        }
    }

    private fun fail(code: DataError): Nothing = throw ConversationDataException(code)

    private fun contextOf(
        past: List<MessageEvidence>,
        current: List<MessageEvidence>,
        targetIds: Set<String>
    ): List<ContextMessage> {
        var precedingText: String? = null
        var previous: MessageEvidence? = null
        val allContext = (past + current).mapIndexedNotNull { i, row ->
            // Stored background does not establish adjacency to the current window.
            if (i == past.size || previous?.observationId != row.observationId ||
                previous?.rowIndex != row.rowIndex - 1) precedingText = null
            previous = row
            row.qualifiedText()?.takeIf { row.direction != Direction.UNKNOWN }?.let { body ->
                val text = body.take(2000).let { if (it.lastOrNull()?.isHighSurrogate() == true) it.dropLast(1) else it }
                ContextMessage(row.direction, text, row.stableMessageId, precedingText).also { if (row.direction != Direction.TIME) precedingText = text }
            } ?: run { precedingText = null; null }
        }
        val background = allContext.indices.filterNot { allContext[it].stableMessageId in targetIds }
            .takeLast(30 - targetIds.size).toSet()
        return immutable(allContext.filterIndexed { i, row -> row.stableMessageId in targetIds || i in background })
    }

}
