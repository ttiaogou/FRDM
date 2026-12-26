package com.freedom.conversation.storage

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import com.freedom.conversation.api.*
import com.freedom.runtimelog.RuntimeLog
import java.io.*
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** One authenticated snapshot for history, tasks, receipts, visits, contact identities and round progress. */
internal class EncryptedConversationStorage(
    context: Context
) : ConversationStorage {
    private val file = AtomicFile(File(context.noBackupFilesDir, "conversation.v2"))
    private val alias = "freedom.conversation.v2"
    private val aad = "com.freedom.conversation/v2".toByteArray(Charsets.UTF_8)

    private fun key(create: Boolean): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        store.getKey(alias, null)?.let { return it as SecretKey }
        check(create) { "MISSING_CONVERSATION_KEY" }
        return KeyGenerator
            .getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            .apply {
                init(
                    KeyGenParameterSpec
                        .Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                        .setKeySize(256)
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setRandomizedEncryptionRequired(true)
                        .build()
                )
            }.generateKey()
    }

    private fun exists() = file.baseFile.exists() || File(file.baseFile.path + ".bak").exists()

    override fun load(): State = load(null)

    private fun load(timing: StorageSaveTiming?): State {
        val plain = readPlain(timing, "old") ?: return State()
        return try {
            timing.timed("old_decode_validate") { ConversationCodec.decode(plain) }
        } finally {
            timing.timed("old_plain_wipe") { plain.fill(0) }
        }
    }

    private fun readPlain(timing: StorageSaveTiming?, prefix: String): ByteArray? {
        if (!timing.timed("${prefix}_exists") { exists() }) return null
        val encoded = timing.timed("${prefix}_read") {
            file.openRead().use { input ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    check(out.size() + n <= MAX_BYTES + 29)
                    out.write(buffer, 0, n)
                }
                out.toByteArray()
            }
        }
        timing?.capacity("${prefix}_cipher_bytes", encoded.size)
        val cipher = timing.timed("${prefix}_cipher_setup") {
            check(encoded.size >= 29 && encoded[0] == 1.toByte())
            Cipher.getInstance("AES/GCM/NoPadding")
        }
        val secret = timing.timed("${prefix}_key") { key(false) }
        timing.timed("${prefix}_cipher_init") {
            cipher.init(Cipher.DECRYPT_MODE, secret, GCMParameterSpec(128, encoded.copyOfRange(1, 13)))
            cipher.updateAAD(aad)
        }
        return timing.timed("${prefix}_decrypt") {
            cipher.doFinal(encoded.copyOfRange(13, encoded.size))
        }.also { timing?.capacity("${prefix}_plain_bytes", it.size) }
    }

    override fun save(state: State) {
        val timing = StorageSaveTiming()
        var success = false
        try {
            val existing = timing.measure("exists") { exists() }
            timing.capacity("existing", if (existing) 1 else 0)
            if (existing) load(timing) // Never overwrite unreadable ciphertext with a new empty store.
            val plain = timing.measure("encode_validate") { ConversationCodec.encode(state) }
            try {
                timing.capacity("new_plain_bytes", plain.size)
                val cipher = timing.measure("new_cipher_setup") { Cipher.getInstance("AES/GCM/NoPadding") }
                val secret = timing.measure("new_key") { key(!existing) }
                timing.measure("new_cipher_init") {
                    cipher.init(Cipher.ENCRYPT_MODE, secret)
                    check(cipher.iv.size == 12)
                    cipher.updateAAD(aad)
                }
                val encoded = timing.measure("encrypt") { byteArrayOf(1) + cipher.iv + cipher.doFinal(plain) }
                timing.capacity("new_cipher_bytes", encoded.size)
                val output = timing.measure("start_write") { file.startWrite() }
                try {
                    timing.measure("write") { output.write(encoded); }
                    timing.measure("fd_sync") { output.fd.sync(); }
                    timing.measure("finish_write") { file.finishWrite(output) }
                } catch (
                    e: Exception
                ) {
                    timing.measure("fail_write") { file.failWrite(output); }
                    throw e
                }
                // The original encoded bytes have already passed codec validation.
                // Authenticate and compare actual persisted plaintext; no redundant re-encoding.
                val readback = readPlain(timing, "readback")
                val actual = timing.measure("readback_required") { checkNotNull(readback) }
                try {
                    timing.measure("compare") { check(plain.contentEquals(actual)) { "CONVERSATION_READBACK_FAILED" } }
                } finally {
                    timing.measure("readback_plain_wipe") { actual.fill(0) }
                }
            } finally {
                timing.measure("new_plain_wipe") { plain.fill(0) }
            }
            success = true
        } finally {
            timing.report(success)
        }
    }
}

/** Local to one actual save. No storage probe, business identifiers or payload contents. */
private class StorageSaveTiming {
    private val started = System.nanoTime()
    private val facts = StringBuilder()
    private var failedStage: String? = null

    inline fun <T> measure(stage: String, action: () -> T): T {
        val before = System.nanoTime()
        try {
            return action()
        } catch (failure: Throwable) {
            if (failedStage == null) failedStage = stage
            facts.append(' ').append(stage).append("_failed=1")
            throw failure
        } finally {
            facts.append(' ').append(stage).append("_us=").append((System.nanoTime() - before) / 1_000L)
        }
    }

    fun capacity(name: String, value: Int) {
        facts.append(' ').append(name).append('=').append(value)
    }

    fun report(success: Boolean) {
        val totalUs = (System.nanoTime() - started) / 1_000L
        val result = "start_ns=$started total_us=$totalUs stage=${if (success) "success" else failedStage ?: "unknown"}$facts"
        if (success) RuntimeLog.normal("EncryptedConversationStorage", "RT01-04-R1.save", result)
        else RuntimeLog.fault("EncryptedConversationStorage", "RT01-04-R1.save", result)
    }
}

private inline fun <T> StorageSaveTiming?.timed(stage: String, action: () -> T): T =
    if (this == null) action() else measure(stage, action)

/** The codec is independent of Android, bounded, versioned, and rejects malformed records. */
internal object ConversationCodec {
    fun encode(state: State): ByteArray {
        val out = object : ByteArrayOutputStream() {
            override fun write(b: Int) {
                if (size() >= MAX_BYTES) throw ConversationDataException(DataError.CAPACITY)
                super.write(b)
            }

            override fun write(
                b: ByteArray,
                off: Int,
                len: Int
            ) {
                if (len > MAX_BYTES - size()) throw ConversationDataException(DataError.CAPACITY)
                super.write(b, off, len)
            }
        }
        validate(state)
        DataOutputStream(out).use { d ->
            d.writeInt(26);
            d.writeInt(state.histories.size)
            state.histories.forEach { h ->
                d.scope(h.scope);
                d.writeLong(h.firstRecordedAtMillis);
                d.writeInt(h.rows.size)
                h.rows.forEach { m ->
                    d.writeUTF(m.observationId);
                    d.writeInt(m.rowIndex);
                    d.writeUTF(m.visualIdentity)
                    d.writeUTF(m.contentRevision);
                    d.nullable(m.stableMessageId)
                    d.writeUTF(m.direction.name);
                    d.writeUTF(m.directionEvidence)
                    d.writeUTF(m.kind.name);
                    d.writeUTF(m.quality.name)
                    d.nullable(m.rawText);
                    d.nullable(m.textProjection);
                    d.writeLong(m.observedAtMillis)
                    d.writeLong(m.messageAtMillis ?: 0)
                    d.writeUTF(m.projectionCoverage.name)
                    d.writeBoolean(m.projectionConfidence != null)
                    m.projectionConfidence?.let(d::writeFloat)
                }
            }
            d.writeInt(state.tasks.size)
            state.tasks.forEach { t ->
                val r = t.request
                d.scope(r.scope);
                d.writeUTF(r.taskId);
                d.writeUTF(r.visitId);
                d.writeInt(r.replyTargets.size)
                r.replyTargets.forEach { target ->
                    d.writeUTF(target.messageId)
                    d.writeUTF(target.revision)
                }
                d.writeUTF(t.state.name);
                d.writeLong(t.createdAtMillis);
                d.writeLong(t.updatedAtMillis);
                d.writeInt(t.segments.size)
                t.segments.forEach { s ->
                    d.writeInt(s.index);
                    d.writeUTF(s.textHash);
                    d.writeUTF(s.state.name)
                    d.nullable(s.dispatchId);
                    d.nullable(s.receiptId)
                    d.writeBoolean(s.originalText != null)
                    s.originalText?.let { text ->
                        d.writeInt(text.length)
                        d.writeChars(text)
                    }
                }
                d.nullable(t.generation?.name)
                d.writeInt(t.rejectedTargetIds.size)
                t.rejectedTargetIds.forEach(d::writeUTF)
            }
            d.writeInt(state.visits.size)
            state.visits.forEach { v ->
                d.writeUTF(v.owner);
                d.writeUTF(v.platform);
                d.writeUTF(v.taskId)
                d.writeUTF(v.nameKey);
                d.writeUTF(v.rowKey);
                d.nullable(v.contactId)
            }
            d.writeInt(0) // Retired round slot in the existing storage format.
            d.writeInt(state.privateReplies.size)
            state.privateReplies.forEach { ledger ->
                d.scope(ledger.scope)
                d.writeInt(ledger.count)
                d.writeBoolean(ledger.imageSent)
                d.writeBoolean(ledger.interceptionEnabled)
                d.nullable(ledger.imageAttempt)
            }
            d.writeInt(state.historicalReceipts.size)
            state.historicalReceipts.forEach { history ->
                d.scope(history.scope)
                d.writeUTF(history.taskId)
                d.writeUTF(history.visitId)
                d.writeLong(history.updatedAtMillis)
                d.writeInt(history.segments.size)
                history.segments.forEach { segment ->
                    d.writeInt(segment.index)
                    d.writeUTF(segment.textHash)
                    d.writeUTF(checkNotNull(segment.dispatchId))
                    d.writeUTF(checkNotNull(segment.receiptId))
                }
            }
        }
        return out.toByteArray()
    }

    fun decode(bytes: ByteArray): State {
        check(bytes.size in 4..MAX_BYTES)
        return DataInputStream(ByteArrayInputStream(bytes)).use { d ->
            val version = d.readInt()
            check(version in 24..26)
            var rows = 0
            val histories = List(d.count(MAX_CONVERSATIONS)) {
                val scope = d.scope();
                val first = d.readLong()
                val messages = List(d.count(MAX_MESSAGES - rows).also { rows += it }) {
                    val observation = d.readUTF();
                    val index = d.readInt();
                    val visual = d.readUTF()
                    val revision = d.readUTF();
                    val stable = d.nullable();
                    val direction = Direction.valueOf(d.readUTF())
                    val directionEvidence = d.readUTF();
                    val kind = Kind.valueOf(d.readUTF())
                    val quality = Quality.valueOf(d.readUTF());
                    val raw = d.nullable();
                    val text = d.nullable()
                    val observed = d.readLong();
                    val message = d.readLong().let { if (it == 0L) null else it }
                    val coverage = ProjectionCoverage.valueOf(d.readUTF())
                    val confidence = if (d.readBoolean()) d.readFloat() else null
                    MessageEvidence(
                        observation, index, visual, revision, stable, direction, directionEvidence,
                        kind, quality, raw, text, observed, message, coverage, confidence
                    )
                }
                History(scope, first, messages)
            }
            val historicalReceipts = mutableListOf<HistoricalSendReceipts>()
            val retiredVisits = mutableSetOf<Pair<ConversationScope, String>>()
            val tasks = List(d.count(MAX_TASKS)) {
                val scope = d.scope()
                val taskId = d.readUTF()
                val visitId = d.readUTF()
                val targets = List(d.count(30)) { BaselineRow(d.readUTF(), d.readUTF()) }
                val request = ReplyRequest(scope, taskId, targets, visitId)
                val storedState = d.readUTF()
                val created = d.readLong()
                val updated = d.readLong()
                val segments = List(d.count(d.available() / 4)) {
                    val index = d.readInt();
                    val hash = d.readUTF();
                    val status = SegmentState.valueOf(d.readUTF())
                    val dispatch = d.nullable();
                    val receipt = d.nullable();
                    val original = if (d.readBoolean()) {
                        val length = d.count(d.available() / 2)
                        String(CharArray(length) { d.readChar() })
                    } else null
                    ReplySegment(index, hash, status, dispatch, receipt, original)
                }
                val generation = d.nullable()?.let { ReplyTask.Generation.valueOf(it) }
                val rejected = List(d.count(30)) { d.readUTF() }
                if (version < 26 && storedState == "INTERCEPTED") {
                    // Old terminal tasks are not executable work or completed replies.
                    check(created > 0 && updated >= created)
                    // A valid old terminal task never contained an unresolved dispatch.
                    // Reject contradictory input instead of silently discarding unknown send evidence.
                    check(segments.none { it.state == SegmentState.SEND_UNKNOWN })
                    val confirmed = segments.filter { it.state == SegmentState.CONFIRMED }
                    if (confirmed.isNotEmpty()) historicalReceipts += HistoricalSendReceipts(
                        scope, taskId, visitId, updated, confirmed
                    )
                    retiredVisits += scope to visitId
                    null
                } else ReplyTask(request, TaskState.valueOf(storedState), created, updated, segments, generation, rejected)
            }.filterNotNull()
            val visits = List(d.count(MAX_VISITS)) {
                val owner = d.readUTF()
                val platform = d.readUTF()
                val taskId = d.readUTF()
                val nameKey = d.readUTF()
                val rowKey = d.readUTF()
                VisitCheckpoint(
                    owner, platform, taskId, nameKey, rowKey,
                    d.nullable()
                )
            }
            val retainedVisits = visits.filterNot { visit ->
                visit.owner == "private-messages" && visit.contactId?.let { contact ->
                    val scope = ConversationScope(visit.platform, contact)
                    (scope to visit.taskId) in retiredVisits && tasks.none {
                        it.request.scope == scope && it.request.visitId == visit.taskId
                    }
                } == true
            }
            // Consume the retired slot without restoring business state.
            repeat(d.count(32)) {
                repeat(3) { d.readUTF() }
                d.readFully(ByteArray(d.count(512 * 1024)))
            }
            val privateReplies = List(d.count(MAX_IDENTITIES)) {
                val scope = d.scope()
                val count = d.count(Int.MAX_VALUE)
                if (version == 24) {
                    // Decode existing v2 facts only; legacy intentions never become executable work.
                    val image = d.readUTF()
                    val interception = d.readUTF()
                    val attempt = d.nullable()
                    val statuses = setOf("NOT_DUE", "PENDING", "COMPLETED")
                    check(image in statuses && interception in statuses)
                    PrivateReplyLedger(scope, count, image == "COMPLETED", interception == "COMPLETED", attempt)
                } else PrivateReplyLedger(scope, count, d.readBoolean(), d.readBoolean(), d.nullable())
            }
            if (version == 26) repeat(d.count(MAX_TASKS)) {
                val scope = d.scope()
                val taskId = d.readUTF()
                val visitId = d.readUTF()
                val updated = d.readLong()
                val segments = List(d.count(d.available() / 4)) {
                    ReplySegment(d.readInt(), d.readUTF(), SegmentState.CONFIRMED, d.readUTF(), d.readUTF())
                }
                historicalReceipts += HistoricalSendReceipts(scope, taskId, visitId, updated, segments)
            }
            check(d.read() == -1)
            State(histories, tasks, retainedVisits, emptyList(), privateReplies, historicalReceipts).also(::validate)
        }
    }

    private fun validate(s: State) {
        check(s.historicalReceipts.size <= MAX_TASKS)
        s.historicalReceipts.forEach { history ->
            requireId(history.taskId)
            requireId(history.visitId)
            check(history.updatedAtMillis > 0 && history.segments.isNotEmpty())
            check(history.segments.all { it.index >= 0 && it.state == SegmentState.CONFIRMED })
            check(history.segments.map { it.index }.distinct().size == history.segments.size)
            history.segments.forEach(::validateSegment)
        }
        check(s.privateReplies.size <= MAX_IDENTITIES)
        check(s.privateReplies.map { it.scope }.distinct().size == s.privateReplies.size)
        s.privateReplies.forEach { ledger ->
            check(ledger.scope.accountId == ConversationScope.LOCAL_PARTITION && ledger.count > 0)
            check(ledger.imageAttempt == null || (!ledger.imageSent &&
                ledger.imageAttempt.isNotBlank() && ledger.imageAttempt.length <= 512))
        }
        check(s.visits.size <= MAX_VISITS)
        check(s.identities.size <= MAX_IDENTITIES)
        check(s.identities.map { it.platform to it.contactId }.distinct().size == s.identities.size)
        check(
            s.visits
                .map { listOf(it.owner, it.platform, it.taskId) }
                .distinct()
                .size == s.visits.size
        )
        check(
            s.histories.size <= MAX_CONVERSATIONS &&
                s.tasks.size <= MAX_TASKS &&
                s.histories.sumOf { it.rows.size } <= MAX_MESSAGES
        )
        check(
            s.histories
                .map { it.scope }
                .distinct()
                .size == s.histories.size
        )
        check(
            s.tasks
                .map { it.request.scope to it.request.taskId }
                .distinct()
                .size == s.tasks.size
        )
        val reservedTargets = HashSet<Pair<ConversationScope, String>>()
        s.tasks.forEach { task ->
            check(task.reservedTargets.all { reservedTargets.add(task.request.scope to it.messageId) })
        }
        s.histories.forEach { h ->
            check(h.firstRecordedAtMillis > 0)
            check(
                h.rows
                    .map { it.observationId to it.rowIndex }
                    .distinct()
                    .size == h.rows.size
            )
            val stable = h.rows.mapNotNull { it.stableMessageId }
            check(stable.distinct().size == stable.size)
        }
        s.tasks.forEach { t ->
            check(
                    t.createdAtMillis > 0 &&
                    t.updatedAtMillis >= t.createdAtMillis
            )
            val targetIds = t.request.replyTargets.map { it.messageId }
            check(t.rejectedTargetIds.distinct().size == t.rejectedTargetIds.size &&
                targetIds.containsAll(t.rejectedTargetIds))
            when (t.generation) {
                null -> check(t.rejectedTargetIds.isEmpty())
                ReplyTask.Generation.REMOTE, ReplyTask.Generation.LOCAL_FALLBACK ->
                    check(t.segments.isNotEmpty() && t.rejectedTargetIds.isEmpty())
                ReplyTask.Generation.INPUT_REJECTED, ReplyTask.Generation.SAFETY_REJECTED ->
                    check(t.state == TaskState.PENDING && t.segments.isEmpty() && t.rejectedTargetIds.isNotEmpty())
            }
            check(t.segments.map { it.index } == t.segments.indices.toList())
            t.segments.forEach(::validateSegment)
            check((t.state == TaskState.SEND_UNKNOWN) == t.segments.any { it.state == SegmentState.SEND_UNKNOWN })
            check(t.state != TaskState.COMPLETED || t.segments.all { it.state == SegmentState.CONFIRMED })
        }
    }

    private fun validateSegment(seg: ReplySegment) {
        requireHash(seg.textHash);
        seg.dispatchId?.let(::requireId);
        seg.receiptId?.let(::requireId)
        seg.originalText?.let { text ->
            check(
                seg.state != SegmentState.CONFIRMED &&
                    hashText(text) == seg.textHash
            )
        }
        when (seg.state) {
            SegmentState.PREPARED -> check(seg.dispatchId == null && seg.receiptId == null)
            SegmentState.SEND_UNKNOWN -> check(seg.dispatchId != null && seg.receiptId == null)
            SegmentState.CONFIRMED -> check(seg.dispatchId != null && seg.receiptId != null)
        }
    }

    private fun DataOutputStream.scope(s: ConversationScope) {
        writeUTF(s.platform);
        writeUTF(s.accountId);
        writeUTF(s.contactId);
        writeUTF(s.conversationId)
    }

    private fun DataInputStream.scope() = ConversationScope(readUTF(), readUTF(), readUTF(), readUTF())

    private fun DataOutputStream.nullable(s: String?) {
        writeBoolean(s != null);
        if (s != null) writeUTF(s)
    }

    private fun DataInputStream.nullable(): String? = if (readBoolean()) readUTF() else null

    private fun DataInputStream.count(max: Int): Int = readInt().also { check(it in 0..max) }
}
