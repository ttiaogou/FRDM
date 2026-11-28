package com.freedom.features.conversation

import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.features.conversation.domain.contact.*
import com.freedom.features.conversation.domain.message.*
import com.freedom.features.conversation.ports.ConversationRepository
import org.junit.Assert.*
import org.junit.Test

class M02PrivateInboxIdentityReuseTest {
    private class Repository : ConversationRepository {
        val profiles = linkedMapOf<String, ContactProfile>()
        val messages = mutableListOf<StoredConversationMessage>()
        var writes = 0
        override fun findContactsByIdentityKeyHash(identityKeyHash: String) =
            profiles.values.filter { it.identityKeyHash == identityKeyHash }
        override fun upsertContact(profile: ContactProfile) {
            writes++
            profiles[profile.contactId] = profile
        }
        override fun contactsSnapshot() = profiles.values.toList()
        override fun messagesForContact(contactId: String) = messages.filter { it.contactId == contactId }
        override fun persistMessages(contactId: String, conversationId: String, identityConfidence: String,
            capturedAtMillis: Long, messages: List<ConversationMessageInput>) = MessageStoreResult()
    }

    private val repository = Repository()
    private var nextId = 0
    private val manager = ContactIdentityManager(repository) { "id-${++nextId}" }
    private fun capture(name: String, id: String) =
        manager.resolveSnapshot("greeting", listOf(ContactIdentityObservation(name, true, id)), 100L).single()
    private fun inbox(vararg observations: ContactIdentityObservation, blocked: Set<Int> = emptySet()) =
        manager.resolvePrivateInboxSnapshot("inbox", observations.toList(), 200L, blocked)
    private fun row(name: String, id: String? = null) = ContactIdentityObservation(name, true, id)

    @Test fun greetingProfileAndHistoryAreReusedWithoutNewIdentityOrWrite() {
        val greeting = capture("小雨", "platform-1")
        val id = requireNotNull(greeting.contactId)
        val conversation = "momo-direct-$id"
        repository.messages += StoredConversationMessage("r", id, conversation, "m", "INCOMING", "TEXT",
            "你好", "VERIFIED", "BUBBLE_GEOMETRY", ScreenRect(0, 1, 10, 2), "PLATFORM_ID_VERIFIED", 1, 1, 1)
        val writes = repository.writes
        val reused = inbox(row(" 小雨 ")).single()
        assertEquals(id, reused.contactId)
        assertEquals(ContactIdentityConfidence.PLATFORM_ID_VERIFIED, reused.confidence)
        assertTrue(reused.reusedFromNickname)
        assertFalse(greeting.reusedFromNickname)
        assertEquals(writes, repository.writes)
        assertEquals(1, repository.profiles.size)
        val history = ContactHistoryResolver(repository).loadDraftHistory(reused, "与小雨对话")!!
        assertEquals(id, history.contactId)
        assertEquals(conversation, history.conversationId)
        assertEquals("你好", history.messages.single().content)
    }

    @Test fun unseenNicknameUsesExistingCaptureAndRenamePreservesContact() {
        val old = capture("旧昵称", "platform-1")
        val unmatched = inbox(row("新昵称")).single()
        assertNull(unmatched.contactId)
        assertEquals(ContactIdentityConfidence.DISPLAY_NAME_PROVISIONAL, unmatched.confidence)
        assertFalse(unmatched.reusedFromNickname)
        val renamed = capture("新昵称", "platform-1")
        assertEquals(old.contactId, renamed.contactId)
        assertEquals("新昵称", repository.profiles.values.single().displayName)
        assertEquals(old.contactId, inbox(row("新昵称")).single().contactId)
        assertNull(inbox(row("旧昵称")).single().contactId)
    }

    @Test fun duplicateStoredNamesRequirePlatformCaptureEvenWhenVisibleRowIsUnique() {
        val one = capture("同名", "platform-1")
        val two = capture("同名", "platform-2")
        val ambiguous = inbox(row("同名")).single()
        assertNull(ambiguous.contactId)
        assertEquals(ContactIdentityConfidence.AMBIGUOUS_DUPLICATE_NAME, ambiguous.confidence)
        assertNotEquals(one.contactId, two.contactId)
        val actual = inbox(row("同名", "platform-2")).single()
        assertEquals(two.contactId, actual.contactId)
        assertFalse(actual.reusedFromNickname)
    }

    @Test fun duplicateVisibleRowsCannotReuseEvenWithOneCachedIdOrInvisibleFormatting() {
        val known = capture("Name", "platform-1")
        val duplicates = inbox(row("Name"), row("Ｎａｍｅ"))
        assertTrue(duplicates.all { it.contactId == null && !it.reusedFromNickname })
        val mixed = inbox(row("Name", "platform-1"), row("Na\u200bme"))
        assertEquals(known.contactId, mixed[0].contactId)
        assertFalse(mixed[0].reusedFromNickname)
        assertNull(mixed[1].contactId)
        assertEquals(ContactIdentityConfidence.AMBIGUOUS_DUPLICATE_NAME, mixed[1].confidence)
    }

    @Test fun knownConflictAndPendingCaptureCannotBeBypassedByNickname() {
        capture("小雨", "platform-1")
        val blocked = inbox(row("小雨"), blocked = setOf(0)).single()
        assertNull(blocked.contactId)
        assertFalse(blocked.reusedFromNickname)
        assertEquals(ContactIdentityConfidence.DISPLAY_NAME_PROVISIONAL, blocked.confidence)
    }

    @Test fun ordinaryCaptureResolverAndNonPrivateRowsNeverUseNicknameShortcut() {
        capture("小雨", "platform-1")
        val ordinary = manager.resolveSnapshot("ordinary", listOf(row("小雨")), 200L).single()
        assertNull(ordinary.contactId)
        val result = inbox(ContactIdentityObservation("小雨", false), row("小雨"))
        assertEquals(ContactIdentityConfidence.NOT_A_PRIVATE_CHAT, result[0].confidence)
        assertNull(result[0].contactId)
        assertTrue(result[1].reusedFromNickname)
    }

    @Test fun knownIdWinsOverNicknameAndUnverifiedProfileIsNotReused() {
        val one = capture("小雨", "platform-1")
        val two = capture("小晴", "platform-2")
        val actual = inbox(row("小雨", "platform-2")).single()
        assertEquals(two.contactId, actual.contactId)
        assertNotEquals(one.contactId, actual.contactId)
        assertFalse(actual.reusedFromNickname)
        repository.profiles["weak"] = ContactProfile("weak", "weak-hash", "未确认", "LEGACY",
            ContactIdentityConfidence.DISPLAY_NAME_PROVISIONAL, 1, 1)
        assertNull(inbox(row("未确认")).single().contactId)
    }
}
