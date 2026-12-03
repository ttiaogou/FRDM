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

/** Independent durable-journal failures cannot be simulated by the in-memory golden fixtures. */
class ReplyLedgerPersistenceTest {
    @get:Rule val temporary = TemporaryFolder()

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
}
