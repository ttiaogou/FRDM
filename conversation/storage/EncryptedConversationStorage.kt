package com.freedom.conversation.storage

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import com.freedom.conversation.api.*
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

    override fun load(): State {
        val plain = readPlain() ?: return State()
        return try {
            ConversationCodec.decode(plain)
        } finally {
            plain.fill(0)
        }
    }

    private fun readPlain(): ByteArray? {
        if (!exists()) return null
        val encoded = file.openRead().use { input ->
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
        check(encoded.size >= 29 && encoded[0] == 1.toByte())
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(false), GCMParameterSpec(128, encoded.copyOfRange(1, 13)))
        cipher.updateAAD(aad)
        return cipher.doFinal(encoded.copyOfRange(13, encoded.size))
    }

    override fun save(state: State) {
        val existing = exists()
        if (existing) load() // Never overwrite unreadable ciphertext with a new empty store.
        val plain = ConversationCodec.encode(state)
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key(!existing))
            check(cipher.iv.size == 12)
            cipher.updateAAD(aad)
            val encoded = byteArrayOf(1) + cipher.iv + cipher.doFinal(plain)
            val output = file.startWrite()
            try {
                output.write(encoded);
                output.fd.sync();
                file.finishWrite(output)
            } catch (
                e: Exception
            ) {
                file.failWrite(output);
                throw e
            }
            // The original encoded bytes have already passed codec validation.
            // Authenticate and compare actual persisted plaintext; no redundant re-encoding.
            val actual = checkNotNull(readPlain())
            try {
                check(plain.contentEquals(actual)) { "CONVERSATION_READBACK_FAILED" }
            } finally {
                actual.fill(0)
            }
        } finally {
            plain.fill(0)
        }
    }
}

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
            d.writeInt(state.rounds.size)
            state.rounds.forEach { round ->
                d.writeUTF(round.owner)
                d.writeUTF(round.platform)
                d.writeUTF(round.roundId)
                val bytes = round.payload.toByteArray(Charsets.UTF_8)
                d.writeInt(bytes.size)
                d.write(bytes)
            }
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
            fun rounds() = List(d.count(MAX_ROUNDS)) {
                val owner = d.readUTF()
                val platform = d.readUTF()
                val id = d.readUTF()
                val payload = ByteArray(d.count(512 * 1024))
                d.readFully(payload)
                val text = payload.toString(Charsets.UTF_8)
                check(text.toByteArray(Charsets.UTF_8).contentEquals(payload))
                VisitRoundCheckpoint(owner, platform, id, text)
            }
            val roundRecords = rounds()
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
                    check(attempt == null || image == "PENDING")
                    check(interception != "COMPLETED" || image != "PENDING")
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
            State(histories, tasks, retainedVisits, emptyList(), roundRecords, privateReplies, historicalReceipts).also(::validate)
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
        check(s.rounds.size <= MAX_ROUNDS && s.rounds.map { it.owner to it.platform }.distinct().size == s.rounds.size)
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
