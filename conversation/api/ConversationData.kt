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
                if (!existing) createTables(db)
                else check(db.version == 1) { "Unsupported conversation database schema" }
                return db
            } catch (failure: Throwable) {
                db.close()
                throw failure
            }
        } finally {
            key.fill(0)
        }
    }

    private fun createTables(db: SQLiteDatabase) {
        db.beginTransaction()
        try {
            db.execSQL("""CREATE TABLE conversation_history (platform TEXT NOT NULL, account_id TEXT NOT NULL, contact_id TEXT NOT NULL, conversation_id TEXT NOT NULL, first_recorded_at INTEGER NOT NULL CHECK(first_recorded_at > 0), PRIMARY KEY (platform, account_id, contact_id, conversation_id))""")
            db.execSQL("""CREATE TABLE message (id INTEGER PRIMARY KEY, platform TEXT NOT NULL, account_id TEXT NOT NULL, contact_id TEXT NOT NULL, conversation_id TEXT NOT NULL, observation_id TEXT NOT NULL, row_index INTEGER NOT NULL CHECK(row_index >= 0), visual_identity TEXT NOT NULL, content_revision TEXT NOT NULL, stable_message_id TEXT, direction TEXT NOT NULL, direction_evidence TEXT NOT NULL, kind TEXT NOT NULL, quality TEXT NOT NULL, raw_text TEXT, text_projection TEXT, observed_at INTEGER NOT NULL CHECK(observed_at > 0), message_at INTEGER CHECK(message_at > 0), projection_coverage TEXT NOT NULL, projection_confidence REAL CHECK(projection_confidence BETWEEN 0 AND 1), UNIQUE (platform, account_id, contact_id, conversation_id, observation_id, row_index), UNIQUE (platform, account_id, contact_id, conversation_id, stable_message_id), FOREIGN KEY (platform, account_id, contact_id, conversation_id) REFERENCES conversation_history (platform, account_id, contact_id, conversation_id) ON DELETE CASCADE)""")
            db.execSQL("""CREATE INDEX message_scope_order ON message (platform, account_id, contact_id, conversation_id, id DESC)""")
            db.execSQL("""CREATE TABLE reply_task (platform TEXT NOT NULL, account_id TEXT NOT NULL, contact_id TEXT NOT NULL, conversation_id TEXT NOT NULL, task_id TEXT NOT NULL, visit_id TEXT NOT NULL, state TEXT NOT NULL CHECK(state IN ('PENDING','COMPLETED','SEND_UNKNOWN')), created_at INTEGER NOT NULL CHECK(created_at > 0), updated_at INTEGER NOT NULL CHECK(updated_at >= created_at), generation TEXT CHECK(generation IN ('REMOTE','LOCAL_FALLBACK','INPUT_REJECTED','SAFETY_REJECTED')), PRIMARY KEY (platform, account_id, contact_id, conversation_id, task_id))""")
            db.execSQL("""CREATE INDEX reply_task_visit ON reply_task (platform, account_id, contact_id, conversation_id, visit_id, state)""")
            db.execSQL("""CREATE TABLE reply_target (platform TEXT NOT NULL, account_id TEXT NOT NULL, contact_id TEXT NOT NULL, conversation_id TEXT NOT NULL, task_id TEXT NOT NULL, target_index INTEGER NOT NULL CHECK(target_index >= 0), message_id TEXT NOT NULL, revision TEXT NOT NULL, rejected INTEGER NOT NULL DEFAULT 0 CHECK(rejected IN (0,1)), reserved INTEGER NOT NULL DEFAULT 1 CHECK(reserved IN (0,1)), PRIMARY KEY (platform, account_id, contact_id, conversation_id, task_id, target_index), UNIQUE (platform, account_id, contact_id, conversation_id, task_id, message_id), FOREIGN KEY (platform, account_id, contact_id, conversation_id, task_id) REFERENCES reply_task (platform, account_id, contact_id, conversation_id, task_id) ON DELETE CASCADE)""")
            db.execSQL("""CREATE UNIQUE INDEX reply_target_reserved ON reply_target (platform, account_id, contact_id, conversation_id, message_id) WHERE reserved = 1""")
            db.execSQL("CREATE INDEX reply_target_message_id ON reply_target(message_id)")
            db.execSQL("""CREATE TABLE reply_segment (platform TEXT NOT NULL, account_id TEXT NOT NULL, contact_id TEXT NOT NULL, conversation_id TEXT NOT NULL, task_id TEXT NOT NULL, segment_index INTEGER NOT NULL CHECK(segment_index >= 0), text_hash TEXT NOT NULL, state TEXT NOT NULL CHECK(state IN ('PREPARED','SEND_UNKNOWN','CONFIRMED')), dispatch_id TEXT, receipt_id TEXT, original_text TEXT, PRIMARY KEY (platform, account_id, contact_id, conversation_id, task_id, segment_index), UNIQUE (platform, account_id, contact_id, conversation_id, receipt_id), CHECK((state = 'PREPARED' AND dispatch_id IS NULL AND receipt_id IS NULL AND original_text IS NOT NULL) OR (state = 'SEND_UNKNOWN' AND dispatch_id IS NOT NULL AND receipt_id IS NULL AND original_text IS NOT NULL) OR (state = 'CONFIRMED' AND dispatch_id IS NOT NULL AND receipt_id IS NOT NULL AND original_text IS NULL)), FOREIGN KEY (platform, account_id, contact_id, conversation_id, task_id) REFERENCES reply_task (platform, account_id, contact_id, conversation_id, task_id) ON DELETE CASCADE)""")
            db.execSQL("""CREATE TABLE visit_checkpoint (owner TEXT NOT NULL, platform TEXT NOT NULL, task_id TEXT NOT NULL, name_key TEXT NOT NULL, row_key TEXT NOT NULL, contact_id TEXT, PRIMARY KEY (owner, platform, task_id))""")
            db.execSQL("""CREATE TABLE private_reply_ledger (platform TEXT NOT NULL, account_id TEXT NOT NULL, contact_id TEXT NOT NULL, conversation_id TEXT NOT NULL, reply_count INTEGER NOT NULL CHECK(reply_count BETWEEN 1 AND 2147483647), image_sent INTEGER NOT NULL CHECK(image_sent IN (0,1)), interception_enabled INTEGER NOT NULL CHECK(interception_enabled IN (0,1)), image_attempt TEXT, CHECK(image_sent = 0 OR image_attempt IS NULL), PRIMARY KEY (platform, account_id, contact_id, conversation_id))""")
            db.setVersion(1)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun readVisit(db: SQLiteDatabase, visit: VisitCheckpoint): VisitCheckpoint? =
        db.rawQuery("SELECT name_key,row_key,contact_id FROM visit_checkpoint WHERE owner=? AND platform=? AND task_id=?",
            arrayOf(visit.owner, visit.platform, visit.taskId)).use {
            if (!it.moveToFirst()) null else VisitCheckpoint(visit.owner, visit.platform, visit.taskId,
                it.getString(0), it.getString(1), if (it.isNull(2)) null else it.getString(2))
        }

    override fun rememberVisit(visit: VisitCheckpoint): VisitCheckpoint {
        try {
            val db = database
            db.beginTransaction()
            try {
                val old = readVisit(db, visit)
                if (old != null) {
                    if (old != visit) fail(DataError.CONFLICT)
                } else {
                    if (visit.contactId != null) fail(DataError.INVALID_EVIDENCE)
                    if (db.rawQuery("SELECT COUNT(*) FROM visit_checkpoint", emptyArray<String>()).use { it.moveToFirst(); it.getInt(0) } >= MAX_VISITS) fail(DataError.CAPACITY)
                    db.execSQL("INSERT INTO visit_checkpoint(owner,platform,task_id,name_key,row_key) VALUES(?,?,?,?,?)",
                        arrayOf(visit.owner, visit.platform, visit.taskId, visit.nameKey, visit.rowKey))
                }
                db.setTransactionSuccessful()
                return old ?: visit
            } finally {
                db.endTransaction()
            }
        } catch (failure: ConversationDataException) {
            throw failure
        } catch (failure: Exception) {
            throw ConversationDataException(DataError.STORAGE_FAILED).apply { initCause(failure) }
        }
    }

    override fun bindVisit(visit: VisitCheckpoint, contactId: String): VisitCheckpoint {
        requireId(contactId)
        try {
            val db = database
            db.beginTransaction()
            try {
                val old = readVisit(db, visit) ?: fail(DataError.NOT_FOUND)
                if (old.copy(contactId = visit.contactId) != visit ||
                    old.contactId != null && old.contactId != contactId) fail(DataError.CONFLICT)
                val next = old.copy(contactId = contactId)
                if (old.contactId != contactId) {
                    db.execSQL("UPDATE visit_checkpoint SET contact_id=? WHERE owner=? AND platform=? AND task_id=?",
                        arrayOf(contactId, visit.owner, visit.platform, visit.taskId))
                }
                db.setTransactionSuccessful()
                return next
            } finally {
                db.endTransaction()
            }
        } catch (failure: ConversationDataException) {
            throw failure
        } catch (failure: Exception) {
            throw ConversationDataException(DataError.STORAGE_FAILED).apply { initCause(failure) }
        }
    }

    override fun clearVisit(visit: VisitCheckpoint): Boolean {
        try {
            val db = database
            db.beginTransaction()
            try {
                val old = readVisit(db, visit)
                val cleared = old == null || old == visit
                if (old != null && cleared) {
                    db.execSQL("DELETE FROM visit_checkpoint WHERE owner=? AND platform=? AND task_id=?",
                        arrayOf(visit.owner, visit.platform, visit.taskId))
                }
                db.setTransactionSuccessful()
                return cleared
            } finally {
                db.endTransaction()
            }
        } catch (failure: ConversationDataException) {
            throw failure
        } catch (failure: Exception) {
            throw ConversationDataException(DataError.STORAGE_FAILED).apply { initCause(failure) }
        }
    }

    override fun savePrivateImageEvidence(scope: ConversationScope, checkpoint: String): Boolean {
        require(checkpoint.isNotBlank() && checkpoint.length <= 512)
        try {
            val db = database
            db.beginTransaction()
            try {
                val args = arrayOf(scope.platform, scope.accountId, scope.contactId, scope.conversationId)
                val saved = db.rawQuery("SELECT image_attempt FROM private_reply_ledger WHERE platform=? AND account_id=? AND contact_id=? AND conversation_id=?", args).use {
                    if (!it.moveToFirst()) false
                    else if (!it.isNull(0)) it.getString(0) == checkpoint
                    else {
                        db.execSQL("UPDATE private_reply_ledger SET image_attempt=? WHERE platform=? AND account_id=? AND contact_id=? AND conversation_id=?",
                            arrayOf(checkpoint, *args))
                        true
                    }
                }
                db.setTransactionSuccessful()
                return saved
            } finally {
                db.endTransaction()
            }
        } catch (failure: ConversationDataException) {
            throw failure
        } catch (failure: Exception) {
            throw ConversationDataException(DataError.STORAGE_FAILED).apply { initCause(failure) }
        }
    }

    override fun clearPrivateImageEvidence(scope: ConversationScope, checkpoint: String): Boolean {
        try {
            val db = database
            db.beginTransaction()
            try {
                val args = arrayOf(scope.platform, scope.accountId, scope.contactId, scope.conversationId)
                val cleared = db.rawQuery("SELECT image_sent,image_attempt FROM private_reply_ledger WHERE platform=? AND account_id=? AND contact_id=? AND conversation_id=?", args).use {
                    when {
                        !it.moveToFirst() || it.getInt(0) != 0 -> false
                        it.isNull(1) -> true
                        it.getString(1) != checkpoint -> false
                        else -> {
                            db.execSQL("UPDATE private_reply_ledger SET image_attempt=NULL WHERE platform=? AND account_id=? AND contact_id=? AND conversation_id=?", args)
                            true
                        }
                    }
                }
                db.setTransactionSuccessful()
                return cleared
            } finally {
                db.endTransaction()
            }
        } catch (failure: ConversationDataException) {
            throw failure
        } catch (failure: Exception) {
            throw ConversationDataException(DataError.STORAGE_FAILED).apply { initCause(failure) }
        }
    }

    override fun completePrivateFollowUp(scope: ConversationScope, image: Boolean, checkpoint: String?): Boolean {
        try {
            val db = database
            db.beginTransaction()
            try {
                val args = arrayOf(scope.platform, scope.accountId, scope.contactId, scope.conversationId)
                val completed = db.rawQuery("SELECT image_sent,interception_enabled,image_attempt FROM private_reply_ledger WHERE platform=? AND account_id=? AND contact_id=? AND conversation_id=?", args).use {
                    when {
                        !it.moveToFirst() -> false
                        it.getInt(if (image) 0 else 1) != 0 -> true
                        image -> {
                            if (checkpoint == null || it.isNull(2) || it.getString(2) != checkpoint) false
                            else {
                                db.execSQL("UPDATE private_reply_ledger SET image_sent=1,image_attempt=NULL WHERE platform=? AND account_id=? AND contact_id=? AND conversation_id=?", args)
                                true
                            }
                        }
                        checkpoint != null -> false
                        else -> {
                            db.execSQL("UPDATE private_reply_ledger SET interception_enabled=1 WHERE platform=? AND account_id=? AND contact_id=? AND conversation_id=?", args)
                            true
                        }
                    }
                }
                db.setTransactionSuccessful()
                return completed
            } finally {
                db.endTransaction()
            }
        } catch (failure: ConversationDataException) {
            throw failure
        } catch (failure: Exception) {
            throw ConversationDataException(DataError.STORAGE_FAILED).apply { initCause(failure) }
        }
    }

    override fun privateReplyProgress(scope: ConversationScope): PrivateReplyFollowUps.Progress {
        try {
            return database.rawQuery("""SELECT reply_count,image_sent,interception_enabled,image_attempt
                FROM private_reply_ledger WHERE platform=? AND account_id=? AND contact_id=? AND conversation_id=?""",
                arrayOf(scope.platform, scope.accountId, scope.contactId, scope.conversationId)).use {
                if (!it.moveToFirst()) PrivateReplyFollowUps.Progress()
                else PrivateReplyFollowUps.Progress(it.getInt(0), it.getInt(1) != 0,
                    it.getInt(2) != 0, if (it.isNull(3)) null else it.getString(3))
            }
        } catch (failure: ConversationDataException) {
            throw failure
        } catch (failure: Exception) {
            throw ConversationDataException(DataError.STORAGE_FAILED).apply { initCause(failure) }
        }
    }

    override fun pendingVisits(owner: String, platform: String): List<VisitCheckpoint> {
        listOf(owner, platform).forEach(::requireId)
        try {
            val visits = mutableListOf<VisitCheckpoint>()
            database.rawQuery("""SELECT task_id,name_key,row_key,contact_id FROM visit_checkpoint
                WHERE owner=? AND platform=? ORDER BY rowid""", arrayOf(owner, platform)).use {
                while (it.moveToNext()) {
                    visits.add(VisitCheckpoint(owner, platform, it.getString(0), it.getString(1),
                        it.getString(2), if (it.isNull(3)) null else it.getString(3)))
                }
            }
            return immutable(visits)
        } catch (failure: ConversationDataException) {
            throw failure
        } catch (failure: Exception) {
            throw ConversationDataException(DataError.STORAGE_FAILED).apply { initCause(failure) }
        }
    }

    override fun recordAppended(scope: ConversationScope, evidence: List<MessageEvidence>) {
        if (evidence.isEmpty()) return
        try {
            val db = database
            db.beginTransaction()
            try {
                val at = System.currentTimeMillis()
                expireHistory(db, scope, at)
                ensureHistory(db, scope, at)
                evidence.forEach { insertMessage(db, scope, it) }
                trimHistory(db, scope, at)
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        } catch (failure: ConversationDataException) {
            throw failure
        } catch (failure: Exception) {
            throw ConversationDataException(DataError.STORAGE_FAILED).apply { initCause(failure) }
        }
    }

    // Keep generation inputs, not all reserved or previously sent targets.
    private fun generationInput(scoped: Boolean): String = """
        EXISTS (SELECT 1 FROM reply_target r JOIN reply_task t
            ON t.platform=r.platform AND t.account_id=r.account_id AND t.contact_id=r.contact_id
            AND t.conversation_id=r.conversation_id AND t.task_id=r.task_id
            WHERE r.message_id=message.stable_message_id
            ${if (scoped) "AND r.platform=message.platform AND r.account_id=message.account_id AND r.contact_id=message.contact_id AND r.conversation_id=message.conversation_id" else ""}
            AND t.state='PENDING' AND (t.generation IS NULL OR t.generation NOT IN ('INPUT_REJECTED','SAFETY_REJECTED'))
            AND NOT EXISTS (SELECT 1 FROM reply_segment s WHERE s.platform=t.platform AND s.account_id=t.account_id
                AND s.contact_id=t.contact_id AND s.conversation_id=t.conversation_id AND s.task_id=t.task_id))
    """.trimIndent()

    private fun expireTasks(db: SQLiteDatabase, scope: ConversationScope?, at: Long) {
        val filter = if (scope == null) "" else "platform=? AND account_id=? AND contact_id=? AND conversation_id=? AND "
        val args = if (scope == null) emptyArray<String>() else arrayOf(scope.platform, scope.accountId, scope.contactId, scope.conversationId)
        db.execSQL("""DELETE FROM reply_task
            WHERE ${filter}updated_at<=?
            AND (state='COMPLETED' OR (state='PENDING' AND NOT EXISTS (
                SELECT 1 FROM reply_segment s WHERE s.platform=reply_task.platform AND s.account_id=reply_task.account_id
                AND s.contact_id=reply_task.contact_id AND s.conversation_id=reply_task.conversation_id
                AND s.task_id=reply_task.task_id AND s.state='CONFIRMED')))
            AND NOT EXISTS (SELECT 1 FROM visit_checkpoint v WHERE reply_task.account_id=?
                AND v.platform=reply_task.platform AND v.contact_id=reply_task.contact_id AND v.task_id=reply_task.visit_id)""",
            arrayOf(*args, (at - RETENTION_MS).toString(), ConversationScope.LOCAL_PARTITION))
    }

    private fun expireHistory(db: SQLiteDatabase, scope: ConversationScope, at: Long) {
        expireTasks(db, scope, at)
        val args = arrayOf(scope.platform, scope.accountId, scope.contactId, scope.conversationId, (at - RETENTION_MS).toString())
        db.execSQL("""DELETE FROM message WHERE platform=? AND account_id=? AND contact_id=? AND conversation_id=?
            AND EXISTS (SELECT 1 FROM conversation_history h WHERE h.platform=message.platform AND h.account_id=message.account_id
                AND h.contact_id=message.contact_id AND h.conversation_id=message.conversation_id AND h.first_recorded_at<=?)
            AND NOT ${generationInput(true)}""", args)
        db.execSQL("""DELETE FROM conversation_history WHERE platform=? AND account_id=? AND contact_id=? AND conversation_id=?
            AND first_recorded_at<=? AND NOT EXISTS (SELECT 1 FROM message m WHERE m.platform=conversation_history.platform
                AND m.account_id=conversation_history.account_id AND m.contact_id=conversation_history.contact_id
                AND m.conversation_id=conversation_history.conversation_id)""", args)
    }

    private fun trimHistory(db: SQLiteDatabase, scope: ConversationScope, at: Long) {
        var excess = db.rawQuery("SELECT COUNT(*) FROM message", emptyArray<String>()).use { it.moveToFirst(); it.getInt(0) } - MAX_MESSAGES
        var histories = db.rawQuery("SELECT COUNT(*) FROM conversation_history", emptyArray<String>()).use { it.moveToFirst(); it.getInt(0) }
        if (excess <= 0 && histories <= MAX_CONVERSATIONS) return
        // Release expired tasks before evaluating protected history at capacity pressure.
        expireTasks(db, null, at)
        // The current scope was expired before insertion; do not expire its new rows again.
        val expired = arrayOf(scope.platform, scope.accountId, scope.contactId, scope.conversationId, (at - RETENTION_MS).toString())
        db.execSQL("""DELETE FROM message WHERE NOT (platform=? AND account_id=? AND contact_id=? AND conversation_id=?)
            AND EXISTS (SELECT 1 FROM conversation_history h WHERE h.platform=message.platform AND h.account_id=message.account_id
                AND h.contact_id=message.contact_id AND h.conversation_id=message.conversation_id AND h.first_recorded_at<=?)
            AND NOT ${generationInput(true)}""", expired)
        db.execSQL("""DELETE FROM conversation_history WHERE NOT (platform=? AND account_id=? AND contact_id=? AND conversation_id=?)
            AND first_recorded_at<=? AND NOT EXISTS (SELECT 1 FROM message m WHERE m.platform=conversation_history.platform
                AND m.account_id=conversation_history.account_id AND m.contact_id=conversation_history.contact_id
                AND m.conversation_id=conversation_history.conversation_id)""", expired)
        excess = db.rawQuery("SELECT COUNT(*) FROM message", emptyArray<String>()).use { it.moveToFirst(); it.getInt(0) } - MAX_MESSAGES
        histories = db.rawQuery("SELECT COUNT(*) FROM conversation_history", emptyArray<String>()).use { it.moveToFirst(); it.getInt(0) }
        if (excess <= 0 && histories <= MAX_CONVERSATIONS) return
        val protected = generationInput(false)
        db.rawQuery("SELECT platform,account_id,contact_id,conversation_id FROM conversation_history ORDER BY first_recorded_at,rowid", emptyArray<String>()).use { h ->
            while ((excess > 0 || histories > MAX_CONVERSATIONS) && h.moveToNext()) {
                val args = Array(4) { h.getString(it) }
                val where = "platform=? AND account_id=? AND contact_id=? AND conversation_id=?"
                val total = db.rawQuery("SELECT COUNT(*) FROM message WHERE $where", args).use { it.moveToFirst(); it.getInt(0) }
                val removable = db.rawQuery("SELECT COUNT(*) FROM message WHERE $where AND NOT $protected", args).use { it.moveToFirst(); it.getInt(0) }
                if (histories > MAX_CONVERSATIONS && removable == total) {
                    db.execSQL("DELETE FROM conversation_history WHERE $where", args)
                    histories--
                    excess -= total
                } else if (excess > 0 && removable > 0) {
                    val remove = minOf(excess, removable)
                    db.execSQL("DELETE FROM message WHERE id IN (SELECT id FROM message WHERE $where AND NOT $protected ORDER BY id LIMIT ?)",
                        arrayOf(*args, remove.toString()))
                    excess -= remove
                    if (remove == total) {
                        db.execSQL("DELETE FROM conversation_history WHERE $where", args)
                        histories--
                    }
                }
            }
        }
        if (excess > 0 || histories > MAX_CONVERSATIONS) fail(DataError.CAPACITY)
    }

    private fun ensureHistory(db: SQLiteDatabase, scope: ConversationScope, at: Long) {
        db.execSQL(
            "INSERT OR IGNORE INTO conversation_history(platform, account_id, contact_id, conversation_id, first_recorded_at) VALUES(?,?,?,?,?)",
            arrayOf(scope.platform, scope.accountId, scope.contactId, scope.conversationId, at)
        )
    }

    private fun insertMessage(db: SQLiteDatabase, scope: ConversationScope, row: MessageEvidence) {
        db.execSQL(
            """INSERT INTO message(platform, account_id, contact_id, conversation_id,
                observation_id, row_index, visual_identity, content_revision, stable_message_id,
                direction, direction_evidence, kind, quality, raw_text, text_projection,
                observed_at, message_at, projection_coverage, projection_confidence)
                VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)""",
            arrayOf(scope.platform, scope.accountId, scope.contactId, scope.conversationId,
                row.observationId, row.rowIndex, row.visualIdentity, row.contentRevision, row.stableMessageId,
                row.direction.name, row.directionEvidence, row.kind.name, row.quality.name, row.rawText,
                row.textProjection, row.observedAtMillis, row.messageAtMillis, row.projectionCoverage.name,
                row.projectionConfidence)
        )
    }

    override fun enqueue(scope: ConversationScope, taskId: String, evidence: List<MessageEvidence>, current: List<MessageEvidence>, visitId: String): Pair<ReplyTask, List<ContextMessage>> {
        try {
            val db = database
            db.beginTransaction()
            try {
                expireHistory(db, scope, System.currentTimeMillis())
                val existing = readTask(db, scope, taskId)
                if (existing != null) {
                    val result = existing to taskContext(scope, taskId)
                    db.setTransactionSuccessful()
                    return result
                }
                val at = System.currentTimeMillis()
                if (db.rawQuery("SELECT COUNT(*) FROM reply_task", emptyArray<String>()).use { it.moveToFirst(); it.getInt(0) } >= MAX_TASKS) {
                    expireTasks(db, null, at)
                    if (db.rawQuery("SELECT COUNT(*) FROM reply_task", emptyArray<String>()).use { it.moveToFirst(); it.getInt(0) } >= MAX_TASKS) fail(DataError.CAPACITY)
                }
                val rows = evidence.filter {
                    it.direction == Direction.INCOMING && !it.nonReplyMedia && it.qualifiedText() != null
                }.take(30).map { it.withLocalIdentity("local-" + java.util.UUID.randomUUID()) }
                if (rows.isEmpty()) fail(DataError.INVALID_EVIDENCE)
                val request = ReplyRequest(scope, taskId, rows.map {
                    BaselineRow(checkNotNull(it.stableMessageId), it.contentRevision)
                }, visitId)
                val task = ReplyTask(request, TaskState.PENDING, at, at, emptyList())
                val selected = rows.associateBy { it.observationId to it.rowIndex }
                val observed = current.map { selected[it.observationId to it.rowIndex] ?: it }
                val ids = request.replyTargets.mapTo(HashSet()) { it.messageId }
                val currentKeys = current.mapTo(HashSet()) { it.observationId to it.rowIndex }
                val backgroundCount = (30 - ids.size - observed.count {
                    it.stableMessageId !in ids && it.direction != Direction.UNKNOWN && it.qualifiedText() != null
                }).coerceAtLeast(0)
                val background = recentBackground(db, scope, Long.MAX_VALUE, backgroundCount, currentKeys)
                ensureHistory(db, scope, at)
                db.execSQL("INSERT INTO reply_task(platform,account_id,contact_id,conversation_id,task_id,visit_id,state,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?)",
                    arrayOf(scope.platform, scope.accountId, scope.contactId, scope.conversationId, taskId, visitId, TaskState.PENDING.name, at, at))
                current.forEach { row ->
                    val chosen = selected[row.observationId to row.rowIndex]
                    if (chosen != null || row.direction == Direction.TIME) {
                        val args = arrayOf(scope.platform, scope.accountId, scope.contactId, scope.conversationId, row.observationId, row.rowIndex.toString())
                        val exists = db.rawQuery("SELECT id FROM message WHERE platform=? AND account_id=? AND contact_id=? AND conversation_id=? AND observation_id=? AND row_index=?", args).use { it.moveToFirst() }
                        if (!exists) insertMessage(db, scope, chosen ?: row)
                        else if (chosen != null) {
                            db.execSQL("""UPDATE message SET visual_identity=?,content_revision=?,stable_message_id=?,direction=?,direction_evidence=?,kind=?,quality=?,raw_text=?,text_projection=?,observed_at=?,message_at=?,projection_coverage=?,projection_confidence=?
                                WHERE platform=? AND account_id=? AND contact_id=? AND conversation_id=? AND observation_id=? AND row_index=?""",
                                arrayOf(chosen.visualIdentity, chosen.contentRevision, chosen.stableMessageId, chosen.direction.name, chosen.directionEvidence, chosen.kind.name, chosen.quality.name, chosen.rawText, chosen.textProjection, chosen.observedAtMillis, chosen.messageAtMillis, chosen.projectionCoverage.name, chosen.projectionConfidence, *args))
                        }
                    }
                }
                request.replyTargets.forEachIndexed { index, target ->
                    db.execSQL("INSERT INTO reply_target(platform,account_id,contact_id,conversation_id,task_id,target_index,message_id,revision) VALUES(?,?,?,?,?,?,?,?)",
                        arrayOf(scope.platform, scope.accountId, scope.contactId, scope.conversationId, taskId, index, target.messageId, target.revision))
                }
                // Every selected identity must actually have been persisted in this scope.
                request.replyTargets.forEach { target ->
                    db.rawQuery("SELECT 1 FROM message WHERE platform=? AND account_id=? AND contact_id=? AND conversation_id=? AND stable_message_id=?",
                        arrayOf(scope.platform, scope.accountId, scope.contactId, scope.conversationId, target.messageId)).use {
                        if (!it.moveToFirst()) fail(DataError.INVALID_EVIDENCE)
                    }
                }
                trimHistory(db, scope, at)
                val result = task to contextOf(background, observed, ids)
                db.setTransactionSuccessful()
                return result
            } finally {
                db.endTransaction()
            }
        } catch (failure: ConversationDataException) {
            throw failure
        } catch (failure: Exception) {
            throw ConversationDataException(DataError.STORAGE_FAILED).apply { initCause(failure) }
        }
    }

    override fun replyFacts(scope: ConversationScope, taskId: String): ReplyTask? {
        try {
            val db = database
            db.beginTransactionNonExclusive()
            try {
                expireTasks(db, scope, System.currentTimeMillis())
                val task = readTask(db, scope, taskId)
                db.setTransactionSuccessful()
                return task
            } finally {
                db.endTransaction()
            }
        } catch (failure: ConversationDataException) {
            throw failure
        } catch (failure: Exception) {
            throw ConversationDataException(DataError.STORAGE_FAILED).apply { initCause(failure) }
        }
    }

    override fun unresolvedVisitReply(scope: ConversationScope, visitId: String): ReplyTask? {
        try {
            val db = database
            db.beginTransactionNonExclusive()
            try {
                expireTasks(db, scope, System.currentTimeMillis())
                val taskId = db.rawQuery("""SELECT task_id FROM reply_task
                    WHERE platform=? AND account_id=? AND contact_id=? AND conversation_id=? AND visit_id=?
                    AND (state='SEND_UNKNOWN' OR (state='PENDING' AND
                        (generation IS NULL OR generation NOT IN ('INPUT_REJECTED','SAFETY_REJECTED'))))
                    ORDER BY rowid LIMIT 1""",
                    arrayOf(scope.platform, scope.accountId, scope.contactId, scope.conversationId, visitId)).use {
                    if (it.moveToFirst()) it.getString(0) else null
                }
                val task = taskId?.let { readTask(db, scope, it) }
                db.setTransactionSuccessful()
                return task
            } finally {
                db.endTransaction()
            }
        } catch (failure: ConversationDataException) {
            throw failure
        } catch (failure: Exception) {
            throw ConversationDataException(DataError.STORAGE_FAILED).apply { initCause(failure) }
        }
    }

    private fun readTask(db: SQLiteDatabase, scope: ConversationScope, taskId: String): ReplyTask? {
        val args = arrayOf(scope.platform, scope.accountId, scope.contactId, scope.conversationId, taskId)
        return db.rawQuery("""SELECT visit_id,state,created_at,updated_at,generation FROM reply_task
            WHERE platform=? AND account_id=? AND contact_id=? AND conversation_id=? AND task_id=?""", args).use { task ->
            if (!task.moveToFirst()) return@use null
            val targets = mutableListOf<BaselineRow>()
            val rejected = mutableListOf<String>()
            db.rawQuery("""SELECT message_id,revision,rejected FROM reply_target
                WHERE platform=? AND account_id=? AND contact_id=? AND conversation_id=? AND task_id=?
                ORDER BY target_index""", args).use {
                while (it.moveToNext()) {
                    val id = it.getString(0)
                    targets.add(BaselineRow(id, it.getString(1)))
                    if (it.getInt(2) != 0) rejected.add(id)
                }
            }
            val segments = mutableListOf<ReplySegment>()
            db.rawQuery("""SELECT segment_index,text_hash,state,dispatch_id,receipt_id,original_text FROM reply_segment
                WHERE platform=? AND account_id=? AND contact_id=? AND conversation_id=? AND task_id=?
                ORDER BY segment_index""", args).use {
                while (it.moveToNext()) {
                    segments.add(ReplySegment(it.getInt(0), it.getString(1), SegmentState.valueOf(it.getString(2)),
                        if (it.isNull(3)) null else it.getString(3),
                        if (it.isNull(4)) null else it.getString(4),
                        if (it.isNull(5)) null else it.getString(5)))
                }
            }
            ReplyTask(ReplyRequest(scope, taskId, targets, task.getString(0)),
                TaskState.valueOf(task.getString(1)), task.getLong(2), task.getLong(3), segments,
                if (task.isNull(4)) null else ReplyTask.Generation.valueOf(task.getString(4)), rejected)
        }
    }

    override fun prepare(scope: ConversationScope, taskId: String, segments: List<String>, generation: ReplyTask.Generation?): ReplyTask {
        try {
            val db = database
            db.beginTransaction()
            try {
                expireTasks(db, scope, System.currentTimeMillis())
                val task = readTask(db, scope, taskId) ?: fail(DataError.NOT_FOUND)
                val hashes = segments.map(::hashText)
                if (task.segments.isNotEmpty()) {
                    if (task.segments.map { it.textHash } != hashes || task.generation != generation) fail(DataError.CONFLICT)
                    db.setTransactionSuccessful()
                    return task
                }
                val at = System.currentTimeMillis()
                val args = arrayOf(scope.platform, scope.accountId, scope.contactId, scope.conversationId, taskId)
                // Preserve the former persisted generation invariants for this task only.
                if (task.rejectedTargetIds.isNotEmpty() ||
                    generation == ReplyTask.Generation.INPUT_REJECTED ||
                    generation == ReplyTask.Generation.SAFETY_REJECTED ||
                    (generation != null && hashes.isEmpty())) fail(DataError.STORAGE_FAILED)
                val prepared = hashes.mapIndexed { index, hash ->
                    ReplySegment(index, hash, SegmentState.PREPARED, originalText = segments[index])
                }
                db.execSQL("UPDATE reply_task SET generation=?,updated_at=? WHERE platform=? AND account_id=? AND contact_id=? AND conversation_id=? AND task_id=?",
                    arrayOf(generation?.name, at, *args))
                prepared.forEach { segment ->
                    db.execSQL("INSERT INTO reply_segment(platform,account_id,contact_id,conversation_id,task_id,segment_index,text_hash,state,original_text) VALUES(?,?,?,?,?,?,?,?,?)",
                        arrayOf(*args, segment.index, segment.textHash, segment.state.name, segment.originalText))
                }
                val result = ReplyTask(task.request, task.state, task.createdAtMillis, at, prepared, generation, task.rejectedTargetIds)
                db.setTransactionSuccessful()
                return result
            } finally {
                db.endTransaction()
            }
        } catch (failure: ConversationDataException) {
            throw failure
        } catch (failure: Exception) {
            throw ConversationDataException(DataError.STORAGE_FAILED).apply { initCause(failure) }
        }
    }

    override fun rejectGeneration(scope: ConversationScope, taskId: String, generation: ReplyTask.Generation, rejectedTargetIds: List<String>): ReplyTask {
        try {
            val db = database
            db.beginTransaction()
            try {
                expireTasks(db, scope, System.currentTimeMillis())
                val task = readTask(db, scope, taskId) ?: fail(DataError.NOT_FOUND)
                val targets = task.request.replyTargets.map { it.messageId }
                if (task.segments.isNotEmpty() || rejectedTargetIds.isEmpty() ||
                    rejectedTargetIds.distinct().size != rejectedTargetIds.size ||
                    !targets.containsAll(rejectedTargetIds) ||
                    generation !in setOf(ReplyTask.Generation.INPUT_REJECTED, ReplyTask.Generation.SAFETY_REJECTED))
                    fail(DataError.INVALID_EVIDENCE)
                val at = System.currentTimeMillis()
                val args = arrayOf(scope.platform, scope.accountId, scope.contactId, scope.conversationId, taskId)
                db.execSQL("UPDATE reply_task SET state=?,generation=?,updated_at=? WHERE platform=? AND account_id=? AND contact_id=? AND conversation_id=? AND task_id=?",
                    arrayOf(TaskState.PENDING.name, generation.name, at, *args))
                val rejected = rejectedTargetIds.toSet()
                targets.forEach { id ->
                    db.execSQL("UPDATE reply_target SET rejected=?,reserved=? WHERE platform=? AND account_id=? AND contact_id=? AND conversation_id=? AND task_id=? AND message_id=?",
                        arrayOf(if (id in rejected) 1 else 0,
                            if (generation != ReplyTask.Generation.INPUT_REJECTED || id in rejected) 1 else 0, *args, id))
                }
                val result = ReplyTask(task.request, TaskState.PENDING, task.createdAtMillis, at, task.segments, generation, rejectedTargetIds)
                db.setTransactionSuccessful()
                return result
            } finally {
                db.endTransaction()
            }
        } catch (failure: ConversationDataException) {
            throw failure
        } catch (failure: Exception) {
            throw ConversationDataException(DataError.STORAGE_FAILED).apply { initCause(failure) }
        }
    }

    override fun recordSendUnknown(scope: ConversationScope, taskId: String, index: Int, dispatchId: String) {
        try {
            val db = database
            db.beginTransaction()
            try {
                expireTasks(db, scope, System.currentTimeMillis())
                val args = arrayOf(scope.platform, scope.accountId, scope.contactId, scope.conversationId, taskId)
                db.rawQuery("SELECT task_id FROM reply_task WHERE platform=? AND account_id=? AND contact_id=? AND conversation_id=? AND task_id=?", args).use {
                    if (!it.moveToFirst()) fail(DataError.NOT_FOUND)
                }
                val state = db.rawQuery("SELECT state FROM reply_segment WHERE platform=? AND account_id=? AND contact_id=? AND conversation_id=? AND task_id=? AND segment_index=?",
                    args + index.toString()).use {
                    if (!it.moveToFirst()) fail(DataError.INVALID_EVIDENCE)
                    SegmentState.valueOf(it.getString(0))
                }
                if (state != SegmentState.CONFIRMED) {
                    requireId(dispatchId)
                    db.execSQL("UPDATE reply_segment SET state='SEND_UNKNOWN',dispatch_id=?,receipt_id=NULL WHERE platform=? AND account_id=? AND contact_id=? AND conversation_id=? AND task_id=? AND segment_index=?",
                        arrayOf(dispatchId, *args, index))
                    db.execSQL("UPDATE reply_task SET state='SEND_UNKNOWN',updated_at=? WHERE platform=? AND account_id=? AND contact_id=? AND conversation_id=? AND task_id=?",
                        arrayOf(System.currentTimeMillis(), *args))
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        } catch (failure: ConversationDataException) {
            throw failure
        } catch (failure: Exception) {
            throw ConversationDataException(DataError.STORAGE_FAILED).apply { initCause(failure) }
        }
    }

    override fun recordNotSent(scope: ConversationScope, taskId: String, index: Int, dispatchId: String) {
        try {
            val db = database
            db.beginTransaction()
            try {
                expireTasks(db, scope, System.currentTimeMillis())
                val args = arrayOf(scope.platform, scope.accountId, scope.contactId, scope.conversationId, taskId)
                db.rawQuery("SELECT task_id FROM reply_task WHERE platform=? AND account_id=? AND contact_id=? AND conversation_id=? AND task_id=?", args).use {
                    if (!it.moveToFirst()) fail(DataError.NOT_FOUND)
                }
                db.rawQuery("SELECT state,dispatch_id FROM reply_segment WHERE platform=? AND account_id=? AND contact_id=? AND conversation_id=? AND task_id=? AND segment_index=?",
                    args + index.toString()).use {
                    if (!it.moveToFirst()) fail(DataError.INVALID_EVIDENCE)
                    if (it.getString(0) != SegmentState.SEND_UNKNOWN.name || it.getString(1) != dispatchId)
                        fail(DataError.CONFLICT)
                }
                db.execSQL("UPDATE reply_segment SET state='PREPARED',dispatch_id=NULL,receipt_id=NULL WHERE platform=? AND account_id=? AND contact_id=? AND conversation_id=? AND task_id=? AND segment_index=?",
                    arrayOf(*args, index))
                val unknown = db.rawQuery("SELECT 1 FROM reply_segment WHERE platform=? AND account_id=? AND contact_id=? AND conversation_id=? AND task_id=? AND state='SEND_UNKNOWN' LIMIT 1", args).use { it.moveToFirst() }
                db.execSQL("UPDATE reply_task SET state=?,updated_at=? WHERE platform=? AND account_id=? AND contact_id=? AND conversation_id=? AND task_id=?",
                    arrayOf(if (unknown) TaskState.SEND_UNKNOWN.name else TaskState.PENDING.name, System.currentTimeMillis(), *args))
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        } catch (failure: ConversationDataException) {
            throw failure
        } catch (failure: Exception) {
            throw ConversationDataException(DataError.STORAGE_FAILED).apply { initCause(failure) }
        }
    }

    override fun recordSent(scope: ConversationScope, taskId: String, index: Int, dispatchId: String) {
        requireId(dispatchId)
        try {
            val db = database
            db.beginTransaction()
            try {
                expireTasks(db, scope, System.currentTimeMillis())
                val args = arrayOf(scope.platform, scope.accountId, scope.contactId, scope.conversationId, taskId)
                val visitId = db.rawQuery("SELECT visit_id FROM reply_task WHERE platform=? AND account_id=? AND contact_id=? AND conversation_id=? AND task_id=?", args).use {
                    if (!it.moveToFirst()) fail(DataError.NOT_FOUND)
                    it.getString(0)
                }
                val alreadyConfirmed = db.rawQuery("SELECT state,receipt_id FROM reply_segment WHERE platform=? AND account_id=? AND contact_id=? AND conversation_id=? AND task_id=? AND segment_index=?", args + index.toString()).use {
                    if (!it.moveToFirst()) fail(DataError.INVALID_EVIDENCE)
                    if (it.getString(0) == SegmentState.CONFIRMED.name) {
                        if (it.getString(1) != dispatchId) fail(DataError.CONFLICT)
                        true
                    } else false
                }
                if (!alreadyConfirmed) {
                    val scopeArgs = args.copyOfRange(0, 4)
                    db.rawQuery("SELECT 1 FROM reply_segment WHERE platform=? AND account_id=? AND contact_id=? AND conversation_id=? AND receipt_id=? LIMIT 1", scopeArgs + dispatchId).use {
                        if (it.moveToFirst()) fail(DataError.CONFLICT)
                    }
                    db.execSQL("UPDATE reply_segment SET state='CONFIRMED',dispatch_id=?,receipt_id=?,original_text=NULL WHERE platform=? AND account_id=? AND contact_id=? AND conversation_id=? AND task_id=? AND segment_index=?",
                        arrayOf(dispatchId, dispatchId, *args, index))
                    val remaining = db.rawQuery("SELECT 1 FROM reply_segment WHERE platform=? AND account_id=? AND contact_id=? AND conversation_id=? AND task_id=? AND state!='CONFIRMED' LIMIT 1", args).use { it.moveToFirst() }
                    val status = if (!remaining) TaskState.COMPLETED else {
                        val unknown = db.rawQuery("SELECT 1 FROM reply_segment WHERE platform=? AND account_id=? AND contact_id=? AND conversation_id=? AND task_id=? AND state='SEND_UNKNOWN' LIMIT 1", args).use { it.moveToFirst() }
                        if (unknown) TaskState.SEND_UNKNOWN else TaskState.PENDING
                    }
                    db.execSQL("UPDATE reply_task SET state=?,updated_at=? WHERE platform=? AND account_id=? AND contact_id=? AND conversation_id=? AND task_id=?",
                        arrayOf(status.name, System.currentTimeMillis(), *args))
                    val privateVisit = status == TaskState.COMPLETED &&
                        scope.accountId == ConversationScope.LOCAL_PARTITION &&
                        db.rawQuery("SELECT 1 FROM visit_checkpoint WHERE owner='private-messages' AND platform=? AND contact_id=? AND task_id=? LIMIT 1",
                            arrayOf(scope.platform, scope.contactId, visitId)).use { it.moveToFirst() }
                    if (privateVisit) {
                        val exists = db.rawQuery("SELECT 1 FROM private_reply_ledger WHERE platform=? AND account_id=? AND contact_id=? AND conversation_id=?", scopeArgs).use { it.moveToFirst() }
                        if (!exists && db.rawQuery("SELECT COUNT(*) FROM private_reply_ledger", emptyArray<String>()).use { it.moveToFirst(); it.getInt(0) } >= MAX_IDENTITIES) fail(DataError.CAPACITY)
                        db.execSQL("""INSERT INTO private_reply_ledger(platform,account_id,contact_id,conversation_id,reply_count,image_sent,interception_enabled)
                            VALUES(?,?,?,?,1,0,0)
                            ON CONFLICT(platform,account_id,contact_id,conversation_id)
                            DO UPDATE SET reply_count=MIN(reply_count+1,2147483647)""", scopeArgs)
                    }
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        } catch (failure: ConversationDataException) {
            throw failure
        } catch (failure: Exception) {
            throw ConversationDataException(DataError.STORAGE_FAILED).apply { initCause(failure) }
        }
    }

    override fun taskContext(scope: ConversationScope, taskId: String): List<ContextMessage> {
        try {
            val db = database
            db.beginTransactionNonExclusive()
            try {
                expireHistory(db, scope, System.currentTimeMillis())
                val args = arrayOf(scope.platform, scope.accountId, scope.contactId, scope.conversationId, taskId)
                val ids = linkedSetOf<String>()
                db.rawQuery("SELECT task_id FROM reply_task WHERE platform=? AND account_id=? AND contact_id=? AND conversation_id=? AND task_id=?", args).use {
                    if (!it.moveToFirst()) fail(DataError.NOT_FOUND)
                }
                db.rawQuery("SELECT message_id FROM reply_target WHERE platform=? AND account_id=? AND contact_id=? AND conversation_id=? AND task_id=? ORDER BY target_index", args).use {
                    while (it.moveToNext()) ids.add(it.getString(0))
                }
                if (ids.isEmpty() || ids.size > 30) fail(DataError.INVALID_EVIDENCE)
                val scopeArgs = args.copyOfRange(0, 4)
                val placeholders = ids.joinToString(",") { "?" }
                val targetRows = mutableListOf<Long>()
                db.rawQuery("SELECT id FROM message WHERE platform=? AND account_id=? AND contact_id=? AND conversation_id=? AND stable_message_id IN ($placeholders) ORDER BY id", scopeArgs + ids.toTypedArray()).use {
                    while (it.moveToNext()) targetRows.add(it.getLong(0))
                }
                if (targetRows.size != ids.size) fail(DataError.INVALID_EVIDENCE)
                val current = mutableListOf<MessageEvidence>()
                db.rawQuery("""SELECT * FROM message WHERE platform=? AND account_id=? AND contact_id=? AND conversation_id=?
                    AND id BETWEEN ? AND ? AND (direction='TIME' OR stable_message_id IN ($placeholders)) ORDER BY id""",
                    scopeArgs + arrayOf(targetRows.first().toString(), targetRows.last().toString()) + ids.toTypedArray()).use {
                    while (it.moveToNext()) current.add(messageOf(it))
                }
                val currentBackground = current.count { it.stableMessageId !in ids &&
                    it.direction != Direction.UNKNOWN && it.qualifiedText() != null }
                val past = recentBackground(db, scope, targetRows.first(),
                    (30 - ids.size - currentBackground).coerceAtLeast(0))
                val result = contextOf(past, current, ids)
                db.setTransactionSuccessful()
                return result
            } finally {
                db.endTransaction()
            }
        } catch (failure: ConversationDataException) {
            throw failure
        } catch (failure: Exception) {
            throw ConversationDataException(DataError.STORAGE_FAILED).apply { initCause(failure) }
        }
    }

    private fun recentBackground(db: SQLiteDatabase, scope: ConversationScope, before: Long, count: Int, excluded: Set<Pair<String, Int>> = emptySet()): List<MessageEvidence> {
        if (count == 0) return emptyList()
        val rows = mutableListOf<MessageEvidence>()
        var boundary = before
        var qualified = 0
        var done = false
        while (!done) {
            var fetched = 0
            db.rawQuery("""SELECT * FROM message WHERE platform=? AND account_id=? AND contact_id=? AND conversation_id=?
                AND id < ? ORDER BY id DESC LIMIT 32""",
                arrayOf(scope.platform, scope.accountId, scope.contactId, scope.conversationId, boundary.toString())).use {
                while (it.moveToNext()) {
                    fetched++
                    boundary = it.getLong(it.getColumnIndexOrThrow("id"))
                    val row = messageOf(it)
                    if ((row.observationId to row.rowIndex) in excluded) continue
                    val admitted = row.direction != Direction.UNKNOWN && row.qualifiedText() != null
                    val next = rows.lastOrNull()
                    rows.add(row)
                    if (qualified >= count && (!admitted || row.direction != Direction.TIME ||
                            next?.observationId != row.observationId || next.rowIndex != row.rowIndex + 1)) {
                        done = true
                        break
                    }
                    if (admitted) qualified++
                }
            }
            if (fetched < 32) done = true
        }
        return rows.asReversed()
    }

    private fun messageOf(row: android.database.Cursor): MessageEvidence {
        fun column(name: String) = row.getColumnIndexOrThrow(name)
        fun text(name: String) = row.getString(column(name))
        fun nullableText(name: String) = column(name).let { if (row.isNull(it)) null else row.getString(it) }
        return MessageEvidence(
            text("observation_id"), row.getInt(column("row_index")), text("visual_identity"),
            text("content_revision"), nullableText("stable_message_id"), Direction.valueOf(text("direction")),
            text("direction_evidence"), Kind.valueOf(text("kind")), Quality.valueOf(text("quality")),
            nullableText("raw_text"), nullableText("text_projection"), row.getLong(column("observed_at")),
            column("message_at").let { if (row.isNull(it)) null else row.getLong(it) },
            ProjectionCoverage.valueOf(text("projection_coverage")),
            column("projection_confidence").let { if (row.isNull(it)) null else row.getFloat(it) }
        )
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
