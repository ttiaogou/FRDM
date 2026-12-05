package com.freedom.data.database

import com.freedom.features.aireply.ai.ReplyLedgerStorageException
import com.freedom.features.aireply.ai.ReplySegmentTaskFactory
import com.freedom.features.aireply.ai.ReplySegmentTaskStatus
import com.freedom.features.aireply.ai.ReplyTaskRecord
import com.freedom.features.aireply.ai.ReplyTaskStatus
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.MessageDigest
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.features.conversation.domain.contact.ContactIdentityConfidence
import com.freedom.features.conversation.domain.message.ConversationMessageInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import java.nio.file.Files
import com.freedom.features.aireply.ai.AiModelConfiguration
import com.freedom.features.aireply.ai.AiModelServiceProvider
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import org.junit.Assert.assertThrows
import com.freedom.data.ai.AiModelConfigurationCodec
import com.freedom.features.aireply.application.message.ChatMessageCandidate
import com.freedom.features.aireply.application.message.ChatMessageParser
import com.freedom.features.aireply.domain.message.ChatMessageDirection
import com.freedom.features.conversation.domain.contact.ContactProfile
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import java.nio.charset.StandardCharsets
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import com.freedom.data.ai.*

private class JvmCipher(keyByte: Byte, private val aad: String) : ConversationStoreCipher {
    private val key = SecretKeySpec(ByteArray(32) { keyByte }, "AES")
    override fun encrypt(plaintext: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        cipher.updateAAD(aad.toByteArray())
        return cipher.iv + cipher.doFinal(plaintext)
    }
    override fun decrypt(ciphertext: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, ciphertext.copyOfRange(0, 12)))
        cipher.updateAAD(aad.toByteArray())
        return cipher.doFinal(ciphertext.copyOfRange(12, ciphertext.size))
    }
}

/** Independent durable-journal failures cannot be simulated by the in-memory golden fixtures. */
class ReplyLedgerPersistenceTest {
    private class CountingCipher(private val delegate: ConversationStoreCipher) : ConversationStoreCipher {
        var encryptCount = 0
        var decryptCount = 0
        var encryptedInputBytes = 0L
        var decryptedInputBytes = 0L
        override fun encrypt(plaintext: ByteArray): ByteArray {
            encryptCount++
            encryptedInputBytes += plaintext.size
            return delegate.encrypt(plaintext)
        }
        override fun decrypt(ciphertext: ByteArray): ByteArray {
            decryptCount++
            decryptedInputBytes += ciphertext.size
            return delegate.decrypt(ciphertext)
        }
        fun reset() {
            encryptCount = 0
            decryptCount = 0
            encryptedInputBytes = 0L
            decryptedInputBytes = 0L
        }
    }

    // PP accepted component regressions, retained in the existing protection file.
    @Test fun originalGreetingSourceSurvivesEncryptedWriteAndStatusTransition() {
        val file = File(temporary.root, "origin-requests.tsv")
        val source = request.copy(originTaskId = "received_greetings", greetingSourceHash = "a".repeat(64))
        val repo = LocalReplyTaskRepository(file, requestCipher)
        repo.save(source)
        assertTrue(repo.updateStatus(source.requestKey, source.requestId, ReplyTaskStatus.SENT, 100L))
        assertEquals(source.copy(status = ReplyTaskStatus.SENT, updatedAtMillis = 100L),
            LocalReplyTaskRepository(file, requestCipher).find(source.requestKey))
        assertFalse(file.readText().contains(pack(source.greetingSourceHash)))
        val legacy = temporary.newFile("pre-origin-requests.tsv").apply { writeText(legacyRequest(request)) }
        val migrated = LocalReplyTaskRepository(legacy, requestCipher).find(request.requestKey)
        assertEquals("", migrated?.originTaskId)
        assertEquals("", migrated?.greetingSourceHash)
    }

    @get:Rule val temporary = TemporaryFolder()

    @Test fun durableRecordPreservesMemoryBufferIdentityAndRejectsIllegalTransition() {
        val file = File(temporary.root, "claim-metadata.tsv")
        val repository = LocalReplyTaskRepository(file, requestCipher) { 10_000L }
        val record = request.copy(status = ReplyTaskStatus.REQUESTED, requestId = "owner-3",
            updatedAtMillis = 3_000L, userId = "user-3", contentHash = "reply-hash",
            createdAtMillis = 2_000L, cooldownUntilMillis = 9_000L, resultCode = "CLAIMED")
        assertTrue(repository.tryClaim(record, 120_000L))
        val reopened = LocalReplyTaskRepository(file, requestCipher) { 10_000L }
        assertEquals(record, reopened.find(record.requestKey))
        assertFalse(reopened.updateStatus(record.requestKey, record.requestId, ReplyTaskStatus.SENT, 4_000L))
        assertEquals(record, repository.find(record.requestKey))
        assertTrue(reopened.updateStatus(record.requestKey, record.requestId, ReplyTaskStatus.MODEL_COMPLETED, 4_000L))
        assertEquals(record.copy(status = ReplyTaskStatus.MODEL_COMPLETED, updatedAtMillis = 4_000L),
            repository.find(record.requestKey))
    }



    private val requestCipher = JvmCipher(1, "request")
    private val segmentCipher = JvmCipher(2, "segment")
    private val request = ReplyTaskRecord("request-key", "conversation", "message-id", "revision",
        ReplyTaskStatus.UNKNOWN, "request-id", 42L, "private-user-id", "content-hash",
        createdAtMillis = 11L, cooldownUntilMillis = 99L, resultCode = "UNCERTAIN")
    private val segment = ReplySegmentTaskFactory.create("request-id", "conversation",
        listOf("敏感分段正文"), 11L).single().copy(
        status = ReplySegmentTaskStatus.UNKNOWN, sentAt = 42L, confirmationId = "receipt",
        sendAttemptStartedAt = 35L, sendWindowSessionKey = "window", sendChatTitleHash = "title-hash",
        preSendOutgoingKeyHashes = setOf("before-a", "before-b"), sendRequestKey = "request-key"
    )
    private fun pack(s: String) = Base64.getUrlEncoder().encodeToString(s.toByteArray())
    private fun hash(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray())
        .joinToString("") { "%02x".format(it) }
    private fun legacyRequest(r: ReplyTaskRecord) = listOf(hash(r.requestKey), pack(r.requestKey),
        pack(r.conversationKey), pack(r.logicalMessageId), pack(r.contentRevision), r.status.name,
        pack(r.requestId), r.updatedAtMillis, pack(r.userId), pack(r.contentHash),
        r.createdAtMillis, r.cooldownUntilMillis, pack(r.resultCode)).joinToString("\t")
    private fun legacySegment() = with(segment) {
        listOf(pack(taskId), pack(requestId), pack(conversationKey), segmentIndex, segmentCount,
            segmentContentHash, status.name, createdAt, sentAt, pack(confirmationId.orEmpty()),
            pack(segmentContent), sendAttemptStartedAt, pack(sendWindowSessionKey.orEmpty()),
            sendChatTitleHash, pack(preSendOutgoingKeyHashes.sorted().joinToString("\n")),
            pack(sendRequestKey.orEmpty()), "v3").joinToString("\t")
    }
    private fun assertStorageFailure(block: () -> Unit) {
        try {
            block()
            fail("Unavailable ledger must not be treated as empty or successful")
        } catch (expected: ReplyLedgerStorageException) {
            assertTrue(expected.reasonCode.startsWith("REPLY_LEDGER_"))
        }
    }

    @Test fun migratesBothLegacyLedgersAndPreservesEverySendField() {
        val requests = temporary.newFile("requests.tsv").apply { writeText(legacyRequest(request)) }
        val segments = temporary.newFile("segments.tsv").apply { writeText(legacySegment()) }
        assertEquals(request, LocalReplyTaskRepository(requests, requestCipher).find(request.requestKey))
        assertEquals(segment, LocalReplySegmentTaskRepository(segments, segmentCipher).find(segment.taskId))
        assertTrue(requests.readText().startsWith("#FREEDOM_REPLY_TASK_STORE\t1\tAES/GCM/NoPadding\n"))
        assertTrue(segments.readText().startsWith("#FREEDOM_REPLY_SEGMENT_STORE\t1\tAES/GCM/NoPadding\n"))
        assertFalse(requests.readText().contains(pack(request.userId)))
        assertFalse(segments.readText().contains(pack(segment.segmentContent)))
        val reopened = LocalReplyTaskRepository(requests, requestCipher)
        assertEquals(request, reopened.find(request.requestKey))
        assertFalse(reopened.tryClaim(request.copy(status = ReplyTaskStatus.REQUESTED), 1L))
        assertEquals(segment, LocalReplySegmentTaskRepository(segments, segmentCipher)
            .findByConversation(segment.conversationKey).single())
    }

    @Test fun historicalShortRowsMigrateWithoutInventingSendEvidence() {
        val requests = temporary.newFile("old-requests.tsv")
        requests.writeText(legacyRequest(request).split('\t').take(8).joinToString("\t"))
        assertEquals(request.copy(userId = "", contentHash = "", createdAtMillis = request.updatedAtMillis,
            cooldownUntilMillis = 0L, resultCode = ""), LocalReplyTaskRepository(requests, requestCipher).find(request.requestKey))
        for (size in listOf(11, 12)) {
            val file = temporary.newFile("old-segment-$size.tsv")
            val fields = legacySegment().split('\t')
            val old = if (size == 11) fields.take(10) + "v1" else fields.take(11) + "v2"
            file.writeText(old.joinToString("\t"))
            val migrated = LocalReplySegmentTaskRepository(file, segmentCipher).find(segment.taskId)
            assertEquals(segment.copy(segmentContent = if (size == 11) "" else segment.segmentContent,
                sendAttemptStartedAt = null, sendWindowSessionKey = null, sendChatTitleHash = null,
                preSendOutgoingKeyHashes = emptySet(), sendRequestKey = null), migrated)
            assertEquals(migrated, LocalReplySegmentTaskRepository(file, segmentCipher).find(segment.taskId))
        }
    }

    @Test fun newWritesAndTransitionsRemainEncryptedAndDurable() {
        val requests = File(temporary.root, "new-requests.tsv")
        val segments = File(temporary.root, "new-segments.tsv")
        val repo = LocalReplyTaskRepository(requests, requestCipher)
        repo.save(request)
        assertTrue(repo.updateStatus(request.requestKey, request.requestId, ReplyTaskStatus.SENT, 100L))
        assertEquals(request.copy(status = ReplyTaskStatus.SENT, updatedAtMillis = 100L),
            LocalReplyTaskRepository(requests, requestCipher).find(request.requestKey))
        val segmentRepo = LocalReplySegmentTaskRepository(segments, segmentCipher)
        segmentRepo.save(segment)
        val sent = segment.copy(status = ReplySegmentTaskStatus.SENT)
        assertTrue(segmentRepo.update(sent))
        assertEquals(sent, LocalReplySegmentTaskRepository(segments, segmentCipher).find(segment.taskId))
        assertFalse(requests.readText().contains(pack(request.userId)))
        assertFalse(segments.readText().contains(pack(segment.segmentContent)))
    }

    @Test fun corruptOrDuplicateLegacyRecordsNeverMigrateOrOverwrite() {
        val requests = temporary.newFile("bad-requests.tsv")
        val segments = temporary.newFile("bad-segments.tsv")
        for (text in listOf(legacyRequest(request) + "\ninvalid", legacyRequest(request) + "\n" + legacyRequest(request), "")) {
            requests.writeText(text)
            assertStorageFailure { LocalReplyTaskRepository(requests, requestCipher).save(request) }
            assertEquals(text, requests.readText())
        }
        for (text in listOf(legacySegment() + "\ninvalid", legacySegment() + "\n" + legacySegment(), "")) {
            segments.writeText(text)
            assertStorageFailure { LocalReplySegmentTaskRepository(segments, segmentCipher).find(segment.taskId) }
            assertEquals(text, segments.readText())
        }
    }

    @Test fun wrongKeyTamperingAndCrossLedgerEnvelopeCannotBecomeEmpty() {
        val requests = File(temporary.root, "authenticated.tsv")
        LocalReplyTaskRepository(requests, requestCipher).save(request)
        val original = requests.readBytes()
        assertStorageFailure { LocalReplyTaskRepository(requests, JvmCipher(9, "request")).find(request.requestKey) }
        assertArrayEquals(original, requests.readBytes())
        assertStorageFailure { LocalReplySegmentTaskRepository(requests, segmentCipher).find(segment.taskId) }
        assertArrayEquals(original, requests.readBytes())
        val text = requests.readText()
        val payload = Base64.getUrlDecoder().decode(text.substringAfter('\n'))
        payload[payload.lastIndex] = (payload.last().toInt() xor 1).toByte()
        requests.writeText(text.substringBefore('\n') + "\n" + Base64.getUrlEncoder().withoutPadding().encodeToString(payload))
        val damaged = requests.readBytes()
        assertStorageFailure { LocalReplyTaskRepository(requests, requestCipher).tryClaim(
            request.copy(status = ReplyTaskStatus.REQUESTED), 1L) }
        assertArrayEquals(damaged, requests.readBytes())
    }

    @Test fun conversationCorruptLegacyRecordsDoNotRewriteOriginal() {
        val dir = temporary.newFolder("conversation")
        val contacts = File(dir, "contacts.v1.tsv")
        val valid = listOf("C", pack("contact"), pack("identity"), pack("display"), pack("source"),
            pack("PLATFORM_ID_VERIFIED"), "1", "2").joinToString("\t")
        val original = "#FREEDOM_CONVERSATION_STORE\t1\n" + valid + "\ninvalid\n"
        contacts.writeText(original)
        try {
            LocalConversationRepository(dir, requestCipher, nowMillis = { 3L })
            fail("Corrupt conversation data must fail before migration")
        } catch (expected: IllegalStateException) {
            assertTrue(expected.message.orEmpty().contains("CONTACT_STORE_RECORD_INVALID"))
        }
        assertEquals(original, contacts.readText())
    }

    @Test fun failedEncryptionAndAtomicPublishDoNotDestroyExistingData() {
        val requests = temporary.newFile("migration-failure.tsv").apply { writeText(legacyRequest(request)) }
        val original = requests.readBytes()
        val failing = object : ConversationStoreCipher {
            override fun encrypt(plaintext: ByteArray): ByteArray = error("injected failure")
            override fun decrypt(ciphertext: ByteArray): ByteArray = error("injected failure")
        }
        assertStorageFailure { LocalReplyTaskRepository(requests, failing).find(request.requestKey) }
        assertArrayEquals(original, requests.readBytes())
        val encryptedFile = File(temporary.root, "existing-encrypted.tsv")
        LocalReplyTaskRepository(encryptedFile, requestCipher).save(request)
        val encryptedBefore = encryptedFile.readBytes()
        val failingWrite = object : ConversationStoreCipher {
            override fun encrypt(plaintext: ByteArray): ByteArray = error("injected write failure")
            override fun decrypt(ciphertext: ByteArray): ByteArray = requestCipher.decrypt(ciphertext)
        }
        assertStorageFailure { LocalReplyTaskRepository(encryptedFile, failingWrite)
            .updateStatus(request.requestKey, request.requestId, ReplyTaskStatus.SENT, 100L) }
        assertArrayEquals(encryptedBefore, encryptedFile.readBytes())
        assertEquals(request, LocalReplyTaskRepository(encryptedFile, requestCipher).find(request.requestKey))
        val blockedTarget = temporary.newFolder("blocked.tsv")
        File(blockedTarget, "sentinel").writeText("keep")
        assertStorageFailure {
            writeReplyLedgerSnapshot(blockedTarget, "#TEST", requestCipher, byteArrayOf(1))
        }
        assertEquals("keep", File(blockedTarget, "sentinel").readText())
        assertFalse(temporary.root.listFiles().orEmpty().any { it.name.endsWith(".tmp") })
    }

    // Durable ownership and independent message records use the existing authenticated cipher fixture.

    @Test fun crossInstanceClaimAndStateUpdatesRequireTheExactOwner() {
        val file = File(temporary.root, "owner-claim.tsv")
        val first = LocalReplyTaskRepository(file, requestCipher) { 10_000L }
        val second = LocalReplyTaskRepository(file, requestCipher) { 10_000L }
        val pending = request.copy(status = ReplyTaskStatus.REQUESTED, requestId = "owner-1",
            updatedAtMillis = 1_000L, createdAtMillis = 1_000L)
        assertTrue(first.tryClaim(pending, 120_000L))
        assertFalse(second.tryClaim(pending.copy(requestId = "owner-2"), 120_000L))
        assertFalse(second.updateStatus(pending.requestKey, "owner-2", ReplyTaskStatus.MODEL_COMPLETED, 2_000L))
        assertTrue(second.updateStatus(pending.requestKey, "owner-1", ReplyTaskStatus.MODEL_COMPLETED, 2_000L))
        assertEquals(ReplyTaskStatus.MODEL_COMPLETED, first.find(pending.requestKey)?.status)
        assertEquals("owner-1", first.find(pending.requestKey)?.requestId)
    }

    @Test fun requestStatusCompareWriteReadbackRejectsStaleOwnerAndSkipsExactRetry() {
        val file = File(temporary.root, "request-compare-write.tsv")
        val repository = LocalReplyTaskRepository(file, requestCipher)
        val claimed = request.copy(status = ReplyTaskStatus.REQUESTED, requestId = "compare-owner",
            updatedAtMillis = 10L)
        assertTrue(repository.tryClaim(claimed, 120_000L))
        val completed = claimed.copy(status = ReplyTaskStatus.MODEL_COMPLETED, updatedAtMillis = 20L)
        assertTrue(repository.updateStatusAndReadBack(claimed, ReplyTaskStatus.MODEL_COMPLETED, 20L))
        assertEquals(completed, LocalReplyTaskRepository(file, requestCipher).find(claimed.requestKey))
        val beforeRetry = file.readBytes()
        assertTrue(repository.updateStatusAndReadBack(completed, ReplyTaskStatus.MODEL_COMPLETED, 20L))
        assertArrayEquals(beforeRetry, file.readBytes())
        assertFalse(repository.updateStatusAndReadBack(claimed, ReplyTaskStatus.FAILED_RETRYABLE, 30L))
        assertArrayEquals(beforeRetry, file.readBytes())
    }

    @Test fun staleRequestedBecomesUnknownAndCannotBeReclaimedAfterReopen() {
        // Preserve the historical just-expired case as well as the existing long-expired case.
        for (ageMillis in listOf(121_000L, 299_000L)) {
            val file = File(temporary.root, "stale-claim-$ageMillis.tsv")
            val now = 1_000L + ageMillis
            val first = LocalReplyTaskRepository(file, requestCipher) { now }
            val pending = request.copy(status = ReplyTaskStatus.REQUESTED, requestId = "old-owner",
                updatedAtMillis = 1_000L, createdAtMillis = 1_000L)
            first.save(pending)
            assertEquals(ReplyTaskStatus.UNKNOWN, first.find(pending.requestKey)?.status)
            val reopened = LocalReplyTaskRepository(file, requestCipher) { now }
            assertFalse(reopened.tryClaim(pending.copy(requestId = "new-owner", updatedAtMillis = now), 120_000L))
            assertEquals(ReplyTaskStatus.UNKNOWN, reopened.find(pending.requestKey)?.status)
            assertNull(reopened.find("missing"))
        }
    }

    @Test fun retryableModelFailureCanBeReclaimedButOldOwnerCannotPublish() {
        val file = File(temporary.root, "model-retry.tsv")
        val first = LocalReplyTaskRepository(file, requestCipher) { 10_000L }
        val pending = request.copy(status = ReplyTaskStatus.REQUESTED, requestId = "first-owner",
            updatedAtMillis = 1_000L, createdAtMillis = 1_000L)
        assertTrue(first.tryClaim(pending, 120_000L))
        assertTrue(first.updateStatus(pending.requestKey, pending.requestId, ReplyTaskStatus.FAILED_RETRYABLE, 2_000L))
        val reopened = LocalReplyTaskRepository(file, requestCipher) { 10_000L }
        assertTrue(reopened.tryClaim(pending.copy(requestId = "second-owner", updatedAtMillis = 3_000L), 120_000L))
        assertEquals(ReplyTaskStatus.REQUESTED, first.find(pending.requestKey)?.status)
        assertFalse(first.updateStatus(pending.requestKey, pending.requestId, ReplyTaskStatus.MODEL_COMPLETED, 4_000L))
        assertTrue(reopened.updateStatus(pending.requestKey, "second-owner", ReplyTaskStatus.MODEL_COMPLETED, 4_000L))
    }

    @Test fun uncertainSendCannotBeReclaimedOrDowngradedByAnotherOwner() {
        val file = File(temporary.root, "unknown-send.tsv")
        val first = LocalReplyTaskRepository(file, requestCipher) { 10_000L }
        val pending = request.copy(status = ReplyTaskStatus.REQUESTED, requestId = "original-owner",
            updatedAtMillis = 1_000L, createdAtMillis = 1_000L)
        assertTrue(first.tryClaim(pending, 120_000L))
        val states = listOf(ReplyTaskStatus.MODEL_COMPLETED, ReplyTaskStatus.DRAFT_APPLIED,
            ReplyTaskStatus.PENDING_SEND, ReplyTaskStatus.SENDING, ReplyTaskStatus.UNKNOWN)
        states.forEachIndexed { index, status ->
            assertTrue(first.updateStatus(pending.requestKey, pending.requestId, status, 1_100L + index * 100L))
        }
        val reopened = LocalReplyTaskRepository(file, requestCipher) { 300_000L }
        assertEquals(ReplyTaskStatus.UNKNOWN, reopened.find(pending.requestKey)?.status)
        assertFalse(reopened.tryClaim(pending.copy(requestId = "another-owner", updatedAtMillis = 300_000L), 120_000L))
        assertFalse(reopened.updateStatus(pending.requestKey, "another-owner", ReplyTaskStatus.FAILED_RETRYABLE, 300_001L))
        assertEquals(ReplyTaskStatus.UNKNOWN, first.find(pending.requestKey)?.status)
    }

    @Test fun encryptedSegmentRecordsKeepIndependentStateAndRejectUnconfirmedReplay() {
        val file = File(temporary.root, "segment-state.tsv")
        val records = ReplySegmentTaskFactory.create("request-2", "conversation-2", listOf("甲", "乙"), 200L)
        assertEquals(listOf(0, 1), records.map { it.segmentIndex })
        assertTrue(records.all { it.segmentCount == 2 && it.status == ReplySegmentTaskStatus.CREATED })
        assertNotEquals(records[0].segmentContentHash, records[1].segmentContentHash)
        val repository = LocalReplySegmentTaskRepository(file, segmentCipher)
        records.forEach(repository::save)
        val first = records.first().copy(status = ReplySegmentTaskStatus.DRAFT_APPLIED)
        assertTrue(repository.update(first))
        val pending = first.copy(status = ReplySegmentTaskStatus.PENDING_SEND)
        assertTrue(repository.update(pending))
        val sending = pending.copy(status = ReplySegmentTaskStatus.SENDING)
        assertTrue(repository.update(sending))
        assertTrue(repository.update(pending))
        assertTrue(repository.update(sending))
        val uncertain = sending.copy(status = ReplySegmentTaskStatus.SENT_UNCONFIRMED)
        assertTrue(repository.update(uncertain))
        val reopened = LocalReplySegmentTaskRepository(file, segmentCipher)
        assertFalse(reopened.update(pending))
        assertEquals(ReplySegmentTaskStatus.SENT_UNCONFIRMED, reopened.find(first.taskId)?.status)
        assertEquals(ReplySegmentTaskStatus.CREATED, reopened.find(records[1].taskId)?.status)
        assertEquals(2, reopened.findByRequest("request-2").size)

        val three = ReplySegmentTaskFactory.create("request-3", "conversation-3", listOf("甲", "乙", "丙"), 300L)
        assertEquals(3, three.size)
        assertEquals(listOf(0, 1, 2), three.map { it.segmentIndex })
        assertTrue(three.all { it.segmentCount == 3 && it.status == ReplySegmentTaskStatus.CREATED })
        assertNotEquals(three[0].segmentContentHash, three[1].segmentContentHash)
    }

    @Test fun durableSegmentIdentityCannotBeReboundOrRewritten() {
        val records = ReplySegmentTaskFactory.create("identity-request", "identity-chat", listOf("甲", "乙"), 100L)
        val original = records.first()
        val draft = original.copy(status = ReplySegmentTaskStatus.DRAFT_APPLIED)
        val variants = listOf(
            draft.copy(requestId = "other-request"),
            draft.copy(conversationKey = "other-chat"),
            draft.copy(segmentIndex = 1),
            draft.copy(segmentCount = 3),
            draft.copy(segmentContentHash = "other-hash"),
            draft.copy(segmentContent = "other-content"),
            draft.copy(createdAt = 101L)
        )
        variants.forEachIndexed { index, invalid ->
            val file = File(temporary.root, "segment-identity-$index.tsv")
            val repository = LocalReplySegmentTaskRepository(file, segmentCipher)
            repository.save(original)
            val before = file.readBytes()
            assertFalse("identity variant $index must not be persisted", repository.update(invalid))
            assertArrayEquals(before, file.readBytes())
            val reopened = LocalReplySegmentTaskRepository(file, segmentCipher)
            assertEquals(original, reopened.find(original.taskId))
            assertTrue(reopened.findByConversation("other-chat").isEmpty())
            assertTrue(reopened.update(draft))
            assertEquals(draft, LocalReplySegmentTaskRepository(file, segmentCipher).find(original.taskId))
        }
    }

    @Test fun confirmedSegmentReceiptCannotBeRewrittenAndExactRetryIsNoOp() {
        val file = File(temporary.root, "confirmed-segment-immutable.tsv")
        val repository = LocalReplySegmentTaskRepository(file, segmentCipher)
        val original = ReplySegmentTaskFactory.create("confirmed-request", "confirmed-chat", listOf("甲"), 100L).single()
        val draft = original.copy(status = ReplySegmentTaskStatus.DRAFT_APPLIED)
        val pending = draft.copy(status = ReplySegmentTaskStatus.PENDING_SEND)
        val sending = pending.copy(status = ReplySegmentTaskStatus.SENDING, sendAttemptStartedAt = 200L,
            sendWindowSessionKey = "window", sendChatTitleHash = "title",
            preSendOutgoingKeyHashes = setOf("before"), sendRequestKey = "owner")
        val confirmed = sending.copy(status = ReplySegmentTaskStatus.SENT, sentAt = 300L, confirmationId = "receipt")
        repository.save(original)
        listOf(draft, pending, sending, confirmed).forEach { assertTrue(repository.update(it)) }
        val before = file.readBytes()
        val reopened = LocalReplySegmentTaskRepository(file, segmentCipher)
        listOf(confirmed.copy(confirmationId = "other-receipt"), confirmed.copy(sentAt = null),
            confirmed.copy(sendRequestKey = "other-owner")).forEach {
            assertFalse(reopened.update(it))
            assertArrayEquals(before, file.readBytes())
            assertEquals(confirmed, reopened.find(confirmed.taskId))
        }
        assertTrue(reopened.update(confirmed))
        assertArrayEquals(before, file.readBytes())
        assertEquals(confirmed, LocalReplySegmentTaskRepository(file, segmentCipher).find(confirmed.taskId))
    }

    @Test fun segmentQueueBatchingBoundsLedgerOperationsForSyntheticRecordSets() {
        for (count in listOf(100, 1_000, 10_000)) {
            val file = File(temporary.root, "batched-segments-$count.tsv")
            val cipher = CountingCipher(JvmCipher(4, "batch-$count"))
            val repository = LocalReplySegmentTaskRepository(file, cipher)
            val records = ReplySegmentTaskFactory.create(
                "request-$count", "conversation-$count", List(count) { "segment-$it" }, 7L
            )

            val firstWrite = repository.saveAllIfAbsentAndReadBack(records)
            assertEquals("all records must be durably read back ($count)", records, firstWrite)
            assertEquals("one encrypted publish ($count)", 1, cipher.encryptCount)
            assertEquals("one durable readback ($count)", 1, cipher.decryptCount)
            val storedBytes = file.length()

            cipher.reset()
            assertEquals(records, repository.saveAllIfAbsentAndReadBack(records))
            assertEquals("an exact queue retry must not rewrite ($count)", 0, cipher.encryptCount)
            assertEquals("one snapshot plus one readback ($count)", 2, cipher.decryptCount)
            assertEquals(storedBytes, file.length())
            assertTrue(cipher.decryptedInputBytes > 0L)
        }
    }

    @Test fun conflictingPartialSegmentQueueIsRejectedWithoutPublishingMissingRows() {
        val file = File(temporary.root, "conflicting-segment-queue.tsv")
        val repository = LocalReplySegmentTaskRepository(file, segmentCipher)
        val expected = ReplySegmentTaskFactory.create(
            "same-request", "same-conversation", listOf("first", "second"), 7L
        )
        repository.save(expected.first().copy(segmentContent = "different"))
        val before = file.readBytes()

        assertNull(repository.saveAllIfAbsentAndReadBack(expected))
        assertArrayEquals(before, file.readBytes())
        assertNull(repository.find(expected.last().taskId))
    }

    @Test fun segmentStateCompareWriteReadbackAndExactSentRetryAvoidExtraFullReads() {
        val file = File(temporary.root, "segment-compare-write.tsv")
        val cipher = CountingCipher(JvmCipher(5, "segment-compare-write"))
        val repository = LocalReplySegmentTaskRepository(file, cipher)
        val created = ReplySegmentTaskFactory.create("compare-request", "compare-chat", listOf("segment"), 1L).single()
        repository.save(created)
        val draft = created.copy(status = ReplySegmentTaskStatus.DRAFT_APPLIED)
        assertTrue(repository.updateAndReadBack(created, draft))
        val pending = draft.copy(status = ReplySegmentTaskStatus.PENDING_SEND)
        assertTrue(repository.updateAndReadBack(draft, pending))
        val sending = pending.copy(status = ReplySegmentTaskStatus.SENDING, sendAttemptStartedAt = 2L,
            sendWindowSessionKey = "window", sendChatTitleHash = "title",
            preSendOutgoingKeyHashes = setOf("before"), sendRequestKey = "owner")
        cipher.reset()
        assertTrue(repository.updateAndReadBack(pending, sending))
        assertEquals(1, cipher.encryptCount)
        assertEquals(2, cipher.decryptCount)
        val sent = sending.copy(status = ReplySegmentTaskStatus.SENT, sentAt = 3L, confirmationId = "receipt")
        assertTrue(repository.updateAndReadBack(sending, sent))
        val beforeRetry = file.readBytes()
        cipher.reset()
        assertTrue(repository.updateAndReadBack(sent, sent))
        assertEquals(0, cipher.encryptCount)
        assertEquals(1, cipher.decryptCount)
        assertArrayEquals(beforeRetry, file.readBytes())
    }

    @Test
    fun repeatedObservationIsDeduplicatedAndSameTextDifferentFingerprintIsPreserved() = ConversationPersistenceFixture().repeatedObservationIsDeduplicatedAndSameTextDifferentFingerprintIsPreserved()

    @Test
    fun ocrCorrectionUpdatesExistingLogicalMessageInsteadOfInsertingAnotherRecord() = ConversationPersistenceFixture().ocrCorrectionUpdatesExistingLogicalMessageInsteadOfInsertingAnotherRecord()

    @Test
    fun messagesForConversationFiltersExactSessionAndOrdersMessagesWithinObservationByScreenPosition() = ConversationPersistenceFixture().messagesForConversationFiltersExactSessionAndOrdersMessagesWithinObservationByScreenPosition()

    private class ConversationPersistenceFixture {
        fun repeatedObservationIsDeduplicatedAndSameTextDifferentFingerprintIsPreserved() {
            val directory = Files.createTempDirectory("freedom-conversation-dedup").toFile()
            try {
                val repository = LocalConversationRepository(directory, JvmCipher(3, "conversation"), nowMillis = { 200L })
                val first = sampleMessage("message-a", "一样的内容")
                val second = sampleMessage("message-b", "一样的内容")
                val initial = repository.persistMessages(
                    "contact-1", "conversation-1", "DISPLAY_NAME_PROVISIONAL", 100L,
                    listOf(first, second)
                )
                assertEquals(2, initial.insertedCount)

                val repeated = repository.persistMessages(
                    "contact-1", "conversation-1", "DISPLAY_NAME_PROVISIONAL", 200L,
                    listOf(first, second)
                )
                assertEquals(0, repeated.insertedCount)
                assertEquals(2, repeated.duplicateObservationCount)
                val stored = repository.messagesForContact("contact-1")
                assertEquals(2, stored.size)
                assertEquals(setOf(2), stored.map { it.observationCount }.toSet())
                assertEquals(setOf(200L), stored.map { it.lastObservedAtMillis }.toSet())
                assertNotEquals(stored[0].recordId, stored[1].recordId)
            } finally {
                directory.deleteRecursively()
            }
        }

        fun ocrCorrectionUpdatesExistingLogicalMessageInsteadOfInsertingAnotherRecord() {
            val directory = Files.createTempDirectory("freedom-conversation-ocr-revision").toFile()
            try {
                val repository = LocalConversationRepository(directory, JvmCipher(3, "conversation"), nowMillis = { 300L })
                val first = sampleMessage("logical-message", "初次 OCR").copy(contentRevision = "rev-1")
                repository.persistMessages("contact-1", "conversation-1", "PLATFORM_ID_VERIFIED", 100L, listOf(first))

                val corrected = first.copy(content = "修正后的 OCR", contentRevision = "rev-2")
                val result = repository.persistMessages(
                    "contact-1", "conversation-1", "PLATFORM_ID_VERIFIED", 200L, listOf(corrected)
                )

                assertEquals(0, result.insertedCount)
                assertEquals(1, result.duplicateObservationCount)
                val stored = repository.messagesForConversation("contact-1", "conversation-1").single()
                assertEquals("修正后的 OCR", stored.content)
                assertEquals("rev-2", stored.contentRevision)
            } finally {
                directory.deleteRecursively()
            }
        }

        fun messagesForConversationFiltersExactSessionAndOrdersMessagesWithinObservationByScreenPosition() {
            val directory = Files.createTempDirectory("freedom-conversation-scope").toFile()
            try {
                val repository = LocalConversationRepository(
                    directory, JvmCipher(3, "conversation"), nowMillis = { 500L }
                )
                repository.persistMessages(
                    "contact-1",
                    "momo-direct-contact-1",
                    ContactIdentityConfidence.PLATFORM_ID_VERIFIED.name,
                    100L,
                    listOf(
                        sampleMessage("lower", "第二条").copy(bounds = ScreenRect(0, 80, 100, 120)),
                        sampleMessage("upper", "第一条").copy(bounds = ScreenRect(0, 20, 100, 60))
                    )
                )
                repository.persistMessages(
                    "contact-1", "another-conversation",
                    ContactIdentityConfidence.PLATFORM_ID_VERIFIED.name, 90L,
                    listOf(sampleMessage("other", "其他会话"))
                )

                val history = repository.messagesForConversation("contact-1", "momo-direct-contact-1")

                assertEquals(listOf("第一条", "第二条"), history.mapNotNull { it.content })
                assertTrue(history.all { it.conversationId == "momo-direct-contact-1" })
            } finally {
                directory.deleteRecursively()
            }
        }

        private fun sampleMessage(fingerprint: String, content: String) = ConversationMessageInput(
            messageFingerprint = fingerprint,
            direction = "INCOMING",
            type = "TEXT",
            content = content,
            contentQuality = "VERIFIED",
            directionEvidence = "EXPLICIT_LAYOUT_HINT",
            bounds = ScreenRect(10, 20, 110, 60)
        )
    }

    @Test
    fun roundTripsProviderSelectionInVersionTwo() = ConfigurationCodecFixture().roundTripsProviderSelectionInVersionTwo()

    @Test
    fun rejectsUnknownVersionAndCorruptedHeader() = ConfigurationCodecFixture().rejectsUnknownVersionAndCorruptedHeader()

    @Test
    fun rejectsTrailingPayloadBytes() = ConfigurationCodecFixture().rejectsTrailingPayloadBytes()

    @Test
    fun migratesLegacyOpenAiConfigurationWithoutLosingKeyOrParameters() = ConfigurationCodecFixture().migratesLegacyOpenAiConfigurationWithoutLosingKeyOrParameters()

    @Test
    fun migratesLegacyDeepSeekConfigurationToDeepSeekProvider() = ConfigurationCodecFixture().migratesLegacyDeepSeekConfigurationToDeepSeekProvider()

    private class ConfigurationCodecFixture {
        fun rejectsUnknownVersionAndCorruptedHeader() {
            val encoded = AiModelConfigurationCodec.encode(AiModelConfiguration())
            val invalidHeader = encoded.copyOf().apply { this[0] = 0 }
            val invalidVersion = encoded.copyOf().apply { this[7] = 3 }
            assertThrows(IllegalArgumentException::class.java) {
                AiModelConfigurationCodec.decode(invalidHeader)
            }
            assertThrows(IllegalArgumentException::class.java) {
                AiModelConfigurationCodec.decode(invalidVersion)
            }
        }

        fun rejectsTrailingPayloadBytes() {
            val encoded = AiModelConfigurationCodec.encode(AiModelConfiguration()) + byteArrayOf(1)
            assertThrows(IllegalArgumentException::class.java) {
                AiModelConfigurationCodec.decode(encoded)
            }
        }

        fun roundTripsProviderSelectionInVersionTwo() {
            val expected = AiModelConfiguration(
                provider = AiModelServiceProvider.DEEPSEEK,
                apiBaseUrl = "https://api.deepseek.com",
                modelName = "deepseek-v4-pro",
                apiKey = "deepseek-secret",
                requestTimeoutMillis = 60_000L
            )
            assertEquals(expected, AiModelConfigurationCodec.decode(AiModelConfigurationCodec.encode(expected)))
        }

        fun migratesLegacyOpenAiConfigurationWithoutLosingKeyOrParameters() {
            val legacy = encodeLegacyV1(
                baseUrl = "https://api.openai.com/v1",
                modelName = "gpt-4o-mini",
                apiKey = "legacy-openai-key"
            )
            val migrated = AiModelConfigurationCodec.decode(legacy)
            assertEquals(AiModelServiceProvider.OPENAI, migrated.provider)
            assertEquals("https://api.openai.com/v1", migrated.apiBaseUrl)
            assertEquals("gpt-4o-mini", migrated.modelName)
            assertEquals("legacy-openai-key", migrated.apiKey)
        }

        fun migratesLegacyDeepSeekConfigurationToDeepSeekProvider() {
            val legacy = encodeLegacyV1(
                baseUrl = "https://api.deepseek.com",
                modelName = "deepseek-chat",
                apiKey = "legacy-deepseek-key"
            )
            val migrated = AiModelConfigurationCodec.decode(legacy)
            assertEquals(AiModelServiceProvider.DEEPSEEK, migrated.provider)
            assertEquals("https://api.deepseek.com", migrated.apiBaseUrl)
            assertEquals("deepseek-chat", migrated.modelName)
            assertEquals("legacy-deepseek-key", migrated.apiKey)
        }

        private fun encodeLegacyV1(
            baseUrl: String,
            modelName: String,
            apiKey: String
        ): ByteArray {
            val output = ByteArrayOutputStream()
            DataOutputStream(output).use { data ->
                data.writeInt(0x46524149)
                data.writeInt(1)
                data.writeUTF(baseUrl)
                data.writeUTF(modelName)
                data.writeUTF(apiKey)
                data.writeDouble(AiModelConfiguration.DEFAULT_TEMPERATURE)
                data.writeInt(AiModelConfiguration.DEFAULT_MAX_OUTPUT_TOKENS)
                data.writeLong(AiModelConfiguration.DEFAULT_REQUEST_TIMEOUT_MILLIS)
            }
            return output.toByteArray()
        }
    }
}


class LocalConversationRepositoryTest {
    @Test
    fun contactProfilesAndMessagesSurviveRepositoryRecreationInEncryptedFiles() {
        val directory = Files.createTempDirectory("freedom-conversation-store").toFile()
        val cipher = TestConversationStoreCipher()
        try {
            val firstRepository = LocalConversationRepository(directory, cipher, nowMillis = { 200L })
            val profile = ContactProfile(
                contactId = "contact-1",
                identityKeyHash = "hashed-name-key",
                displayName = "张三",
                identitySource = "NORMALIZED_DISPLAY_NAME",
                confidence = ContactIdentityConfidence.DISPLAY_NAME_PROVISIONAL,
                firstSeenAtMillis = 100L,
                lastSeenAtMillis = 100L
            )
            firstRepository.upsertContact(profile)
            val message = sampleMessage("fingerprint-1", "你好")
            val firstWrite = firstRepository.persistMessages(
                contactId = profile.contactId,
                conversationId = "momo-direct-contact-1",
                identityConfidence = profile.confidence.name,
                capturedAtMillis = 200L,
                messages = listOf(message)
            )
            assertEquals(1, firstWrite.insertedCount)

            val contactsFile = directory.resolve("contacts.v1.tsv")
            val messagesFile = directory.resolve("messages.v1.tsv")
            assertTrue(contactsFile.readText().startsWith("#FREEDOM_CONVERSATION_STORE\t2\tAES/GCM/NoPadding"))
            assertTrue(messagesFile.readText().startsWith("#FREEDOM_CONVERSATION_STORE\t2\tAES/GCM/NoPadding"))
            assertFalse(contactsFile.readText().contains("张三"))
            assertFalse(messagesFile.readText().contains("你好"))

            val restartedRepository = LocalConversationRepository(directory, cipher, nowMillis = { 200L })
            assertEquals(profile, restartedRepository.contactsSnapshot().single())
            val restored = restartedRepository.messagesForContact(profile.contactId).single()
            assertEquals("你好", restored.content)
            assertEquals("fingerprint-1", restored.messageFingerprint)
            assertEquals(200L, restored.firstObservedAtMillis)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun versionOneBase64StoreIsMigratedToEncryptedStoreWithoutLosingHistory() {
        val directory = Files.createTempDirectory("freedom-conversation-migration").toFile()
        val cipher = TestConversationStoreCipher()
        try {
            val fields = listOf(
                "M", "record-1", "contact-1", "conversation-1", "fingerprint-1", "INCOMING", "TEXT",
                "历史消息", "VERIFIED", "EXPLICIT_LAYOUT_HINT", "10", "20", "110", "60",
                "DISPLAY_NAME_PROVISIONAL", "100", "100", "1"
            )
            val encodedRecord = fields.mapIndexed { index, value ->
                if (index == 0 || index in 10..13 || index >= 15) value else encodeLegacy(value)
            }.joinToString("\t")
            directory.resolve("messages.v1.tsv").writeText(
                "#FREEDOM_CONVERSATION_STORE\t1\n$encodedRecord\n",
                StandardCharsets.UTF_8
            )

            val repository = LocalConversationRepository(directory, cipher, nowMillis = { 100L })
            assertEquals("历史消息", repository.messagesForContact("contact-1").single().content)
            val migratedText = directory.resolve("messages.v1.tsv").readText()
            assertTrue(migratedText.startsWith("#FREEDOM_CONVERSATION_STORE\t2\tAES/GCM/NoPadding"))
            assertFalse(migratedText.contains("#FREEDOM_CONVERSATION_STORE\t1"))
            assertFalse(migratedText.contains("历史消息"))
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun tamperedEncryptedStoreFailsClosed() {
        val directory = Files.createTempDirectory("freedom-conversation-tamper").toFile()
        val cipher = TestConversationStoreCipher()
        try {
            val repository = LocalConversationRepository(directory, cipher, nowMillis = { 200L })
            repository.persistMessages(
                "contact-1", "conversation-1", "DISPLAY_NAME_PROVISIONAL", 200L,
                listOf(sampleMessage("fingerprint", "仅用于完整性验证"))
            )
            val file = directory.resolve("messages.v1.tsv")
            val lines = file.readLines()
            val bytes = Base64.getUrlDecoder().decode(lines[1])
            bytes[bytes.lastIndex] = (bytes.last().toInt() xor 0x01).toByte()
            file.writeText(lines[0] + "\n" + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes) + "\n")

            assertThrows(Exception::class.java) {
                LocalConversationRepository(directory, cipher, nowMillis = { 200L })
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun appendingReplyPersistsOnlyTheNewMessageUsingRealParserFingerprints() {
        val directory = Files.createTempDirectory("freedom-conversation-append").toFile()
        try {
            val cipher = TestConversationStoreCipher()
            val repository = LocalConversationRepository(directory, cipher, nowMillis = { 300L })
            val parser = ChatMessageParser()
            val list = ScreenRect(0, 293, 720, 1359)
            fun row(index: Int, top: Int, bottom: Int, direction: ChatMessageDirection) =
                ChatMessageCandidate(
                    rowIndex = index,
                    rowBounds = ScreenRect(0, top, 720, bottom),
                    bubbleBounds = if (direction == ChatMessageDirection.INCOMING)
                        ScreenRect(140, top + 10, 390, bottom - 10)
                    else ScreenRect(410, top + 10, 650, bottom - 10),
                    listBounds = list,
                    text = "相同正文",
                    explicitDirectionHint = direction
                )
            val first = listOf(
                row(0, 434, 554, ChatMessageDirection.INCOMING),
                row(1, 554, 674, ChatMessageDirection.INCOMING)
            )
            val second = first + row(2, 674, 864, ChatMessageDirection.OUTGOING)
            fun inputs(rows: List<ChatMessageCandidate>, batchId: String) = parser.parse(rows).map {
                ConversationMessageInput(
                    messageFingerprint = it.stableLogicalMessageId,
                    direction = it.direction.name,
                    type = it.type.name,
                    content = it.content,
                    contentQuality = it.contentQuality.name,
                    directionEvidence = it.directionEvidence.name,
                    bounds = it.bounds,
                    contentRevision = it.effectiveContentRevision,
                    observationBatchId = batchId,
                    observationRowIndex = it.observationRowIndex
                )
            }
            val initial = repository.persistMessages(
                "contact-1", "conversation-1", "PLATFORM_ID_VERIFIED", 100L, inputs(first, "before")
            )
            assertEquals(2, initial.insertedCount)
            val appended = repository.persistMessages(
                "contact-1", "conversation-1", "PLATFORM_ID_VERIFIED", 200L, inputs(second, "after")
            )
            assertEquals(1, appended.insertedCount)
            assertEquals(2, appended.duplicateObservationCount)
            assertEquals(0, appended.rejectedCount)
            val reopened = LocalConversationRepository(directory, cipher, nowMillis = { 300L })
            val stored = reopened.messagesForConversation("contact-1", "conversation-1")
            assertEquals(3, stored.size)
            assertEquals(listOf("INCOMING", "INCOMING", "OUTGOING"), stored.map { it.direction })
            assertEquals(listOf(2, 2, 1), stored.map { it.observationCount })
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun observationBatchAndRowOrderWinOverDelayedScreenRefreshPosition() {
        val directory = Files.createTempDirectory("freedom-conversation-batch-order").toFile()
        try {
            val repository = LocalConversationRepository(
                directory, TestConversationStoreCipher(), nowMillis = { 500L }
            )
            val firstBatch = listOf(
                sampleMessage("first", "第一条").copy(
                    observationBatchId = "batch-001", observationRowIndex = 0,
                    bounds = ScreenRect(0, 400, 100, 440)
                ),
                sampleMessage("second", "第二条").copy(
                    observationBatchId = "batch-001", observationRowIndex = 1,
                    bounds = ScreenRect(0, 100, 100, 140)
                )
            )
            repository.persistMessages(
                "contact-1", "conversation-1", ContactIdentityConfidence.PLATFORM_ID_VERIFIED.name,
                100L, firstBatch
            )
            repository.persistMessages(
                "contact-1", "conversation-1", ContactIdentityConfidence.PLATFORM_ID_VERIFIED.name,
                100L, listOf(
                    sampleMessage("third", "第三条").copy(
                        observationBatchId = "batch-002", observationRowIndex = 0,
                        bounds = ScreenRect(0, 10, 100, 50)
                    )
                )
            )

            assertEquals(listOf("第一条", "第二条", "第三条"),
                repository.messagesForConversation("contact-1", "conversation-1").mapNotNull { it.content })
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun expiredConversationHistoryIsRemovedOnNextRepositoryAccess() {
        val directory = Files.createTempDirectory("freedom-conversation-retention").toFile()
        try {
            var now = 100L * ConversationStoreRetentionPolicy.DEFAULT_MAX_AGE_MILLIS
            val repository = LocalConversationRepository(
                directory = directory,
                cipher = TestConversationStoreCipher(),
                retentionPolicy = ConversationStoreRetentionPolicy(10L * DAY_MILLIS),
                nowMillis = { now }
            )
            repository.persistMessages(
                "contact-1", "conversation-1", "DISPLAY_NAME_PROVISIONAL", now - 9L * DAY_MILLIS,
                listOf(sampleMessage("fingerprint", "将过期的消息"))
            )
            assertEquals(1, repository.messagesForContact("contact-1").size)
            now += 2L * DAY_MILLIS
            assertTrue(repository.messagesForContact("contact-1").isEmpty())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun incompleteIdentityOrFingerprintIsNotPersisted() {
        val directory = Files.createTempDirectory("freedom-conversation-reject").toFile()
        try {
            val repository = LocalConversationRepository(directory, TestConversationStoreCipher(), nowMillis = { 100L })
            val result = repository.persistMessages(
                contactId = "",
                conversationId = "conversation-1",
                identityConfidence = "UNRESOLVED",
                capturedAtMillis = 100L,
                messages = listOf(sampleMessage("fingerprint", "内容"))
            )
            assertEquals(1, result.rejectedCount)
            assertNull(repository.messagesForContact("contact-1").firstOrNull())
        } finally {
            directory.deleteRecursively()
        }
    }

    private fun sampleMessage(fingerprint: String, content: String) = ConversationMessageInput(
        messageFingerprint = fingerprint,
        direction = "INCOMING",
        type = "TEXT",
        content = content,
        contentQuality = "VERIFIED",
        directionEvidence = "EXPLICIT_LAYOUT_HINT",
        bounds = ScreenRect(10, 20, 110, 60)
    )

    private fun encodeLegacy(value: String): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(value.toByteArray(StandardCharsets.UTF_8))

    private class TestConversationStoreCipher : ConversationStoreCipher {
        private val key: SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

        override fun encrypt(plaintext: ByteArray): ByteArray {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val encrypted = cipher.doFinal(plaintext)
            return cipher.iv + encrypted
        }

        override fun decrypt(ciphertext: ByteArray): ByteArray {
            val iv = ciphertext.copyOfRange(0, 12)
            val encrypted = ciphertext.copyOfRange(12, ciphertext.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
            return cipher.doFinal(encrypted)
        }
    }

    private companion object {
        const val DAY_MILLIS = 24L * 60L * 60L * 1000L
    }
}


class LocalReplyTaskRepositoryTest {

    private val segmentCipher = JvmCipher(2, "segment")












    @Test
    fun sendEvidenceSurvivesSegmentLedgerReopenAndUnknownTransition() {
        val file = File.createTempFile("reply-segments", ".tsv")
        file.delete()
        try {
            val repository = LocalReplySegmentTaskRepository(file, segmentCipher)
            val created = com.freedom.features.aireply.ai.ReplySegmentTaskRecord(
                taskId = "request:segment:0", requestId = "request",
                conversationKey = "conversation", segmentIndex = 0, segmentCount = 1,
                segmentContentHash = "content-hash", segmentContent = "你好",
                status = com.freedom.features.aireply.ai.ReplySegmentTaskStatus.CREATED,
                createdAt = 1L
            )
            repository.save(created)
            assertTrue(repository.update(created.copy(
                status = com.freedom.features.aireply.ai.ReplySegmentTaskStatus.DRAFT_APPLIED)))
            assertTrue(repository.update(created.copy(
                status = com.freedom.features.aireply.ai.ReplySegmentTaskStatus.PENDING_SEND)))
            val proof = created.copy(
                status = com.freedom.features.aireply.ai.ReplySegmentTaskStatus.SENDING,
                sendAttemptStartedAt = 2L, sendWindowSessionKey = "pkg|21|7|conversation=conversation",
                sendChatTitleHash = "title-hash", preSendOutgoingKeyHashes = setOf("one", "two"),
                sendRequestKey = "request-key"
            )
            assertTrue(repository.update(proof))
            val reopened = LocalReplySegmentTaskRepository(file, segmentCipher)
            assertEquals(proof, reopened.find(proof.taskId))
            assertTrue(reopened.update(proof.copy(
                status = com.freedom.features.aireply.ai.ReplySegmentTaskStatus.UNKNOWN)))
            assertEquals(com.freedom.features.aireply.ai.ReplySegmentTaskStatus.UNKNOWN,
                LocalReplySegmentTaskRepository(file, segmentCipher).find(proof.taskId)?.status)
            assertEquals(setOf("one", "two"),
                LocalReplySegmentTaskRepository(file, segmentCipher).find(proof.taskId)?.preSendOutgoingKeyHashes)
        } finally {
            file.delete()
        }
    }

    @Test
    fun legacySegmentRowsWithoutSendProofRemainReadableAndUnproven() {
        val file = File.createTempFile("reply-segments-legacy", ".tsv")
        try {
            fun encoded(value: String) = java.util.Base64.getUrlEncoder().encodeToString(value.toByteArray())
            file.writeText(listOf(encoded("old:segment:0"), encoded("old"), encoded("conversation"),
                "0", "1", "content-hash", "UNKNOWN", "1", "", encoded(""),
                encoded("你好"), "v2").joinToString("\t"))
            val original = LocalReplySegmentTaskRepository(file, segmentCipher).find("old:segment:0")
            assertEquals(com.freedom.features.aireply.ai.ReplySegmentTaskStatus.UNKNOWN, original?.status)
            assertNull(original?.sendAttemptStartedAt)
            assertNull(original?.sendWindowSessionKey)
            assertTrue(original?.preSendOutgoingKeyHashes?.isEmpty() == true)
        } finally {
            file.delete()
        }
    }

    private fun record(key: String, requestId: String, updatedAt: Long) = ReplyTaskRecord(
        requestKey = key,
        conversationKey = "conversation",
        logicalMessageId = "logical-message",
        contentRevision = "revision",
        status = ReplyTaskStatus.REQUESTED,
        requestId = requestId,
        updatedAtMillis = updatedAt
    )
}

class AiModelConfigurationCodecTest {
    @Test fun roundTripsCompleteConfiguration() {
        val expected = AiModelConfiguration(
            apiBaseUrl = "https://api.example.com/v1",
            modelName = "example-model",
            apiKey = "secret-configuration-key",
            temperature = 0.7,
            maxOutputTokens = 1_024,
            requestTimeoutMillis = 45_000L
        )
        val decoded = AiModelConfigurationCodec.decode(AiModelConfigurationCodec.encode(expected))
        assertEquals(expected, decoded)
    }

    @Test fun roundTripsEmptyInitialConfiguration() {
        val expected = AiModelConfiguration()
        assertEquals(expected, AiModelConfigurationCodec.decode(AiModelConfigurationCodec.encode(expected)))
    }











    @Test fun preservesLegacyCustomCompatibleEndpoint() {
        val legacy = encodeLegacyV1(
            baseUrl = "https://gateway.example.com/v1",
            modelName = "company-model",
            apiKey = "legacy-custom-key"
        )
        val migrated = AiModelConfigurationCodec.decode(legacy)
        assertEquals(AiModelServiceProvider.CUSTOM_OPENAI_COMPAT, migrated.provider)
        assertEquals("https://gateway.example.com/v1", migrated.apiBaseUrl)
        assertEquals("company-model", migrated.modelName)
        assertEquals("legacy-custom-key", migrated.apiKey)
    }

    private fun encodeLegacyV1(
        baseUrl: String,
        modelName: String,
        apiKey: String
    ): ByteArray {
        val output = ByteArrayOutputStream()
        DataOutputStream(output).use { data ->
            data.writeInt(0x46524149)
            data.writeInt(1)
            data.writeUTF(baseUrl)
            data.writeUTF(modelName)
            data.writeUTF(apiKey)
            data.writeDouble(AiModelConfiguration.DEFAULT_TEMPERATURE)
            data.writeInt(AiModelConfiguration.DEFAULT_MAX_OUTPUT_TOKENS)
            data.writeLong(AiModelConfiguration.DEFAULT_REQUEST_TIMEOUT_MILLIS)
        }
        return output.toByteArray()
    }


}
