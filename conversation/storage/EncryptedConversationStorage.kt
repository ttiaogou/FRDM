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

/** One authenticated snapshot for history, claims, receipts, visits, contact identities and round progress. */
internal class EncryptedConversationStorage(
    context: Context
) : ConversationStorage {
    private val file = AtomicFile(File(context.noBackupFilesDir, "conversation.v1"))
    private val alias = "freedom.conversation.v1"
    private val aad = "com.freedom.conversation/v1".toByteArray(Charsets.UTF_8)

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
            d.writeInt(15);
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
                d.nullable(h.latestChainStart)
                d.writeInt(h.pendingReplyIds.size)
                h.pendingReplyIds.forEach(d::writeUTF)
            }
            d.writeInt(state.tasks.size)
            state.tasks.forEach { t ->
                val r = t.request
                d.scope(r.scope);
                d.writeUTF(r.taskId);
                d.writeInt(r.replyTargets.size)
                r.replyTargets.forEach { target ->
                    d.writeUTF(target.messageId)
                    d.writeUTF(target.revision)
                }
                d.writeUTF(t.state.name);
                d.nullable(t.claimId);
                d.writeInt(t.attempt)
                d.writeLong(t.createdAtMillis);
                d.writeLong(t.updatedAtMillis);
                d.writeLong(t.cooldownUntilMillis)
                d.writeInt(t.segments.size)
                t.segments.forEach { s ->
                    d.writeInt(s.index);
                    d.writeUTF(s.textHash);
                    d.writeUTF(s.state.name)
                    d.nullable(s.dispatchId);
                    d.nullable(s.receiptId)
                    d.nullable(s.confirmedMessageId);
                    d.nullable(s.confirmedRevision)
                    d.writeBoolean(s.baseline != null)
                    s.baseline?.let { baseline ->
                        d.writeInt(baseline.rows.size)
                        baseline.rows.forEach { row ->
                            d.writeUTF(row.messageId);
                            d.writeUTF(row.revision)
                        }
                    }
                    d.nullable(s.originalText)
                    d.writeBoolean(s.inputSeed != null);
                    s.inputSeed?.let(d::writeLong)
                    d.writeInt(s.verifiedInputPrefix)
                }
                d.writeBoolean(t.continuationBaseline != null)
                t.continuationBaseline?.let { baseline ->
                    d.writeInt(baseline.rows.size)
                    baseline.rows.forEach { row ->
                        d.writeUTF(row.messageId);
                        d.writeUTF(row.revision)
                    }
                }
                d.nullable(t.continuationProjection)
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
                d.nullable(v.contactId);
                d.nullable(v.replyTaskId)
                d.writeBoolean(v.ownsContinuedReply)
            }
            d.writeInt(state.identities.size)
            state.identities.forEach { identity ->
                d.writeUTF(identity.platform)
                d.writeUTF(identity.contactId)
                d.writeUTF(identity.nickname)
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
                d.writeUTF(ledger.image.name)
                d.writeUTF(ledger.interception.name)
                d.nullable(ledger.imageAttempt)
            }
        }
        return out.toByteArray()
    }

    fun decode(bytes: ByteArray): State {
        check(bytes.size in 4..MAX_BYTES)
        val version = DataInputStream(ByteArrayInputStream(bytes)).use { it.readInt() }
        check(version in 1..15)
        if (version !in 10..11) return decodeLayout(bytes, messageLayout = version >= 13)
        // Two independent historical candidates reused these numbers. Accept
        // only one complete authenticated, validated layout; never guess.
        val main = try { decodeLayout(bytes, messageLayout = false) } catch (_: Exception) { null }
        val message = try { decodeLayout(bytes, messageLayout = true) } catch (_: Exception) { null }
        check((main == null) != (message == null))
        return main ?: checkNotNull(message)
    }

    private fun decodeLayout(bytes: ByteArray, messageLayout: Boolean): State =
        DataInputStream(ByteArrayInputStream(bytes)).use { d ->
            val version = d.readInt()
            check(version in 1..15)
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
                    // Old rows retain their original evidence but lack current projection admission.
                    val coverage = if (version >= 3) ProjectionCoverage.valueOf(d.readUTF()) else ProjectionCoverage.NONE
                    val confidence = if (version >= 3 && d.readBoolean()) d.readFloat() else null
                    MessageEvidence(
                        observation, index, visual, revision, stable, direction, directionEvidence,
                        kind, quality, raw, text, observed, message, coverage, confidence
                    )
                }
                val chainStart = if (version >= 5) d.nullable() else null
                val pending = if (messageLayout && version >= 11) List(d.count(MAX_MESSAGES)) { d.readUTF() } else emptyList()
                History(scope, first, messages, chainStart, pending)
            }
            val tasks = List(d.count(MAX_TASKS)) {
                val scope = d.scope()
                val taskId = d.readUTF()
                val targets = if (messageLayout && version >= 10) List(d.count(30)) {
                    BaselineRow(d.readUTF(), d.readUTF())
                } else {
                    // Older tasks prove only their single recorded trigger.
                    val id = d.nullable()
                    val revision = d.nullable()
                    check((id == null) == (revision == null))
                    if (id == null) emptyList() else listOf(BaselineRow(id, checkNotNull(revision)))
                }
                val request = ReplyRequest(scope, taskId, targets)
                val state = TaskState.valueOf(d.readUTF());
                val claim = d.nullable();
                val attempt = d.readInt()
                val created = d.readLong();
                val updated = d.readLong();
                val cooldown = d.readLong()
                val segments = List(d.count(MAX_SEGMENTS)) {
                    val index = d.readInt();
                    val hash = d.readUTF();
                    val status = SegmentState.valueOf(d.readUTF())
                    val dispatch = d.nullable();
                    val receipt = d.nullable();
                    val message = d.nullable();
                    val revision = d.nullable()
                    val baseline = if (version >= 2 && d.readBoolean()) SendBaseline(
                        List(d.count(MAX_MESSAGES)) {
                            BaselineRow(d.readUTF(), d.readUTF())
                        }
                    ) else null
                    val original = if (version >= 4) d.nullable() else null
                    val seed = if (version >= 4 && d.readBoolean()) d.readLong() else null
                    val prefix = if (version >= 4) d.readInt() else 0
                    ReplySegment(index, hash, status, dispatch, receipt, message, revision, baseline, original, seed, prefix)
                }
                val continuation = if (version >= 4 && d.readBoolean()) SendBaseline(
                    List(d.count(MAX_MESSAGES)) {
                        BaselineRow(d.readUTF(), d.readUTF())
                    }
                ) else null
                val projection = if (version >= 4) d.nullable() else null
                val generation = if (messageLayout && version >= 11) d.nullable()?.let { ReplyTask.Generation.valueOf(it) } else null
                val rejected = if (messageLayout && version >= 11) List(d.count(30)) { d.readUTF() } else emptyList()
                ReplyTask(request, state, claim, attempt, created, updated, cooldown, segments, continuation, projection,
                    generation, rejected)
            }
            val visits = if (version >= 6) List(d.count(MAX_VISITS)) {
                val owner = d.readUTF()
                val platform = d.readUTF()
                val taskId = d.readUTF()
                val nameKey = d.readUTF()
                val rowKey = d.readUTF()
                // Consume retired count only in historical layouts; it never enters the model.
                if (version < 15 && (version < 7 || d.readBoolean())) check(d.readInt() > 0)
                VisitCheckpoint(
                    owner, platform, taskId, nameKey, rowKey,
                    d.nullable(), d.nullable(),
                    if (version >= 14) d.readBoolean() else false
                )
            } else emptyList()
            fun identities() = List(d.count(MAX_IDENTITIES)) {
                ContactIdentity(d.readUTF(), d.readUTF(), d.readUTF())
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
            fun privateReplies(): List<PrivateReplyLedger> {
                var total = 0
                return List(d.count(MAX_IDENTITIES)) {
                    val scope = d.scope()
                    val count = if (version >= 12) d.count(Int.MAX_VALUE) else {
                        // v10/v11 candidate snapshots contained permanent receipt hashes.
                        // Validate the historical layout once and preserve the exact count.
                        val legacyCount = d.count(65536 - total)
                        total += legacyCount
                        val hashes = HashSet<String>()
                        repeat(legacyCount) { check(hashes.add(d.readUTF().also(::requireHash))) }
                        legacyCount
                    }
                    if (version >= 11) PrivateReplyLedger(scope, count,
                        PrivateReplyFollowUps.Status.valueOf(d.readUTF()),
                        PrivateReplyFollowUps.Status.valueOf(d.readUTF()), d.nullable())
                    else PrivateReplyLedger(scope, count)
                }
            }
            fun finish(identities: List<ContactIdentity>, rounds: List<VisitRoundCheckpoint>,
                       privateReplies: List<PrivateReplyLedger> = emptyList()): State {
                check(d.read() == -1)
                return State(histories, tasks, visits, identities, rounds, privateReplies).also(::validate)
            }
            when {
                version >= 12 || version >= 10 && !messageLayout -> finish(identities(), rounds(), privateReplies())
                version >= 9 -> finish(identities(), rounds())
                version == 8 -> {
                    // Main v8 stored identities; the isolated RG candidate v8 stored rounds.
                    // Accept only a complete, unambiguous authenticated layout.
                    d.mark(MAX_BYTES)
                    val identityState = try { finish(identities(), emptyList()) } catch (_: Exception) { null }
                    d.reset()
                    val roundState = try { finish(emptyList(), rounds()) } catch (_: Exception) { null }
                    check(identityState != null || roundState != null)
                    check(identityState == null || roundState == null ||
                        identityState.identities.isEmpty() && roundState.rounds.isEmpty())
                    identityState ?: checkNotNull(roundState)
                }
                else -> finish(emptyList(), emptyList())
            }
        }

    private fun validate(s: State) {
        check(s.privateReplies.size <= MAX_IDENTITIES)
        check(s.privateReplies.map { it.scope }.distinct().size == s.privateReplies.size)
        s.privateReplies.forEach { ledger ->
            check(ledger.scope.accountId == ConversationScope.LOCAL_PARTITION && ledger.count > 0)
            check(ledger.imageAttempt == null || (ledger.image == PrivateReplyFollowUps.Status.PENDING &&
                ledger.imageAttempt.isNotBlank() && ledger.imageAttempt.length <= 512))
            check(ledger.interception != PrivateReplyFollowUps.Status.COMPLETED ||
                ledger.image != PrivateReplyFollowUps.Status.PENDING)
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
            check(h.pendingReplyIds.size <= MAX_MESSAGES && h.pendingReplyIds.distinct().size == h.pendingReplyIds.size)
            if (h.pendingReplyIds.isNotEmpty()) {
                val incomingIds = h.rows.filter { it.direction == Direction.INCOMING && it.kind != Kind.SYSTEM }
                    .mapNotNullTo(HashSet()) { it.stableMessageId }
                check(h.pendingReplyIds.all { it in incomingIds && (h.scope to it) !in reservedTargets })
            }
            h.latestChainStart?.let { start ->
                val index = h.rows.indexOfFirst { it.stableMessageId == start }
                check(index >= 0 && h.rows.drop(index).all { it.stableMessageId != null })
            }
        }
        s.tasks.forEach { t ->
            check(
                t.attempt >= 0 &&
                    t.createdAtMillis > 0 &&
                    t.updatedAtMillis >= t.createdAtMillis &&
                    t.cooldownUntilMillis >= 0 &&
                    t.segments.size <= MAX_SEGMENTS
            )
            val targetIds = t.request.replyTargets.map { it.messageId }
            check(t.rejectedTargetIds.distinct().size == t.rejectedTargetIds.size &&
                targetIds.containsAll(t.rejectedTargetIds))
            when (t.generation) {
                null -> check(t.rejectedTargetIds.isEmpty())
                ReplyTask.Generation.REMOTE, ReplyTask.Generation.LOCAL_FALLBACK ->
                    check(targetIds.isNotEmpty() && t.segments.isNotEmpty() && t.rejectedTargetIds.isEmpty())
                ReplyTask.Generation.INPUT_REJECTED ->
                    check(t.safetyTerminal && t.segments.isEmpty() && t.rejectedTargetIds.isNotEmpty())
                ReplyTask.Generation.SAFETY_REJECTED ->
                    check(t.safetyTerminal && t.segments.isEmpty() && targetIds.isNotEmpty() &&
                        t.rejectedTargetIds.toSet() == targetIds.toSet())
            }
            check((t.continuationBaseline == null) == (t.continuationProjection == null))
            t.continuationProjection?.let(::requireHash)
            t.claimId?.let(::requireId)
            if (t.state == TaskState.INTERCEPTED) {
                check((t.attempt == 0) == (t.claimId == null))
                check(t.continuationBaseline == null && t.continuationProjection == null)
                check(t.segments.none { it.state == SegmentState.SEND_UNKNOWN || it.originalText != null })
                check(t.segments.isEmpty() || t.segments.any { it.state == SegmentState.PREPARED })
            } else {
                check((t.state != TaskState.PENDING) == (t.claimId != null))
                check((t.attempt == 0) == (t.state == TaskState.PENDING))
            }
            check(t.segments.map { it.index } == t.segments.indices.toList())
            var unconfirmed = false
            t.segments.forEach { seg ->
                requireHash(seg.textHash);
                seg.dispatchId?.let(::requireId);
                seg.receiptId?.let(::requireId)
                check((seg.originalText == null) == (seg.inputSeed == null))
                check(seg.verifiedInputPrefix in 0..(seg.originalText?.length ?: 0))
                seg.originalText?.let { text ->
                    check(
                        seg.state != SegmentState.CONFIRMED &&
                            text.isNotBlank() &&
                            text.length <= 2000 &&
                            hashText(text) == seg.textHash
                    )
                }
                check(!unconfirmed || seg.state == SegmentState.PREPARED)
                when (seg.state) {
                    SegmentState.PREPARED -> check(seg.dispatchId == null && seg.receiptId == null && seg.baseline == null)
                    SegmentState.SEND_UNKNOWN -> check(seg.dispatchId != null && seg.receiptId == null)
                    SegmentState.CONFIRMED -> check(seg.dispatchId != null && seg.receiptId != null)
                }
                check((seg.state == SegmentState.CONFIRMED) == (seg.confirmedMessageId != null))
                check((seg.state == SegmentState.CONFIRMED) == (seg.confirmedRevision != null))
                seg.confirmedMessageId?.let(::requireId)
                seg.confirmedRevision?.let(::requireHash)
                if (seg.state != SegmentState.CONFIRMED) unconfirmed = true
            }
            check((t.state == TaskState.SEND_UNKNOWN) == t.segments.any { it.state == SegmentState.SEND_UNKNOWN })
            check(t.state != TaskState.COMPLETED || t.segments.all { it.state == SegmentState.CONFIRMED })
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
