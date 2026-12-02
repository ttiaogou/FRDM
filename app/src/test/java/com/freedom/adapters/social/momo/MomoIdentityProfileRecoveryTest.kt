package com.freedom.adapters.social.momo

import com.freedom.core.accessibility.api.WindowRef
import com.freedom.core.accessibility.api.GestureSubmission
import com.freedom.core.accessibility.gesture.GestureExecutionStatus
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.features.conversation.domain.contact.ContactIdentityConfidence
import com.freedom.features.conversation.domain.contact.ContactIdentityManager
import com.freedom.features.conversation.domain.contact.ContactProfile
import com.freedom.features.conversation.domain.contact.ContactRowIdentity
import com.freedom.features.conversation.domain.message.ConversationMessageInput
import com.freedom.features.conversation.domain.message.MessageStoreResult
import com.freedom.features.conversation.ports.ConversationRepository
import com.freedom.features.aireply.ports.ContactIdentityCaptureRequestResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import com.freedom.features.aireply.ports.ChatUnreadStatus
import com.freedom.features.aireply.ports.ChatUnreadEvidenceSource
import com.freedom.features.aireply.ports.ChatFireStatus
import com.freedom.features.conversation.domain.contact.ContactIdentityObservation
import com.freedom.features.conversation.domain.message.StoredConversationMessage
import org.junit.Assert.assertNotEquals
import com.freedom.features.aireply.domain.message.*
import org.junit.Assert.*

/** Shared adapter policy regression for G-PRIVATE and G-GREETINGS identity acquisition. */
class MomoIdentityProfileRecoveryTest {
    @Test
    fun unsafeOrConflictingUnreadEvidenceNeverBecomesSelectableProof() {
        momoStatusNewInvalidOrCrossRowGeometryNeverProducesReadOrUnread()
        invalidOrOffRowBadgeGeometryIsIgnored()
        contradictoryUnreadEvidenceBecomesUnknown()
        firePresenceDoesNotBecomeUnreadWithoutSameRowUnreadEvidence()
    }

    private fun momoStatusNewInvalidOrCrossRowGeometryNeverProducesReadOrUnread() {
        val invalidBounds = MomoChatListSessionPolicy.inspectUnreadEvidence(
            viewId = "com.immomo.momo:id/chatlist_item_tv_status_new",
            text = "0", contentDescription = null,
            boundsValid = false, intersectsRow = true, containedInRow = true
        )
        val crossesRow = MomoChatListSessionPolicy.inspectUnreadEvidence(
            viewId = "com.immomo.momo:id/chatlist_item_tv_status_new",
            text = "2", contentDescription = null,
            boundsValid = true, intersectsRow = true, containedInRow = false
        )
        assertEquals(ChatUnreadStatus.UNKNOWN, invalidBounds.status)
        assertEquals(ChatUnreadStatus.UNKNOWN, crossesRow.status)
        assertEquals(MomoStatusNewDisposition.UNKNOWN_INVALID_BOUNDS, invalidBounds.statusNewDisposition)
        assertEquals(MomoStatusNewDisposition.UNKNOWN_OUTSIDE_ROW, crossesRow.statusNewDisposition)
    }

    private fun invalidOrOffRowBadgeGeometryIsIgnored() {
        val evidence = MomoChatListSessionPolicy.inspectUnreadEvidence(
            viewId = "com.immomo.momo:id/iv_unread_badge",
            text = null,
            contentDescription = null,
            boundsValid = true,
            intersectsRow = false
        )
        assertEquals(ChatUnreadStatus.UNKNOWN, evidence.status)
    }

    private fun contradictoryUnreadEvidenceBecomesUnknown() {
        val unread = MomoChatUnreadEvidence(
            ChatUnreadStatus.UNREAD, 2, ChatUnreadEvidenceSource.ACCESSIBILITY_LABEL
        )
        val read = MomoChatUnreadEvidence(
            ChatUnreadStatus.READ, 0, ChatUnreadEvidenceSource.SEMANTIC_VIEW_ID
        )
        val merged = MomoChatListSessionPolicy.mergeUnreadEvidence(unread, read)
        assertEquals(ChatUnreadStatus.UNKNOWN, merged.status)
        assertEquals(ChatUnreadEvidenceSource.CONFLICTING, merged.source)
    }

    private fun firePresenceDoesNotBecomeUnreadWithoutSameRowUnreadEvidence() {
        assertEquals(
            ChatFireStatus.FIRE_PRESENT,
            classifyMomoFireStatus(true, ChatUnreadStatus.READ, 0)
        )
        assertEquals(
            ChatFireStatus.FIRE_UNKNOWN,
            classifyMomoFireStatus(true, ChatUnreadStatus.UNKNOWN, null)
        )
    }

    private val window = WindowRef("com.immomo.momo", "ProfileActivity", 6L, 2104)

    @Test
    fun repeatedUnsubmittedSwipesRecoverOnTheSameWindowAfterBoundedWait() {
        val gate = MomoSayHiProfileDeferredRetryGate(sameWindowProbeDelayMs = 500L)
        assertTrue(gate.mayAttempt(window, 1000L))
        gate.onDeferred("first", window, 1000L)
        assertFalse(gate.mayAttempt(window, 1499L))
        assertTrue(gate.mayAttempt(window, 1500L))
        gate.onDeferred("second", window, 1500L)
        assertFalse(gate.mayAttempt(window, 2499L))
        // A duplicate callback is not a new failure or a renewed deadline.
        gate.onDeferred("second", window, 2499L)
        assertTrue(gate.mayAttempt(window, 2500L))
        repeat(12) { index -> gate.onDeferred("later-$index", window, 3000L + index) }
        assertFalse(gate.mayAttempt(window, 33010L))
        assertTrue(gate.mayAttempt(window, 33011L))
        assertTrue(gate.mayAttempt(window.copy(generation = 7L), 33012L))
        gate.reset()
        assertTrue(gate.mayAttempt(window, 0L))
    }

    @Test
    fun rejectedAndDeferredProfileScrollsShareRetryBudgetWithoutClaimingCompletion() {
        // Both existing adapter owners call this same production classification and gate.
        val gate = MomoSayHiProfileDeferredRetryGate(sameWindowProbeDelayMs = 500L)
        fun result(status: GestureExecutionStatus, id: String, at: Long) =
            gate.settle(MomoSayHiProfileDeferredRetryGate.classifyResult(status), id, window, at)

        assertEquals(ProfileScrollOutcome.RETRYABLE_NOT_EXECUTED, result(GestureExecutionStatus.REJECTED, "rejected", 1000L))
        assertFalse(gate.mayAttempt(window, 1499L))
        assertTrue(gate.mayAttempt(window, 1500L))
        assertEquals(ProfileScrollOutcome.RETRYABLE_NOT_EXECUTED, result(GestureExecutionStatus.DEFERRED, "deferred", 1500L))
        assertFalse(gate.mayAttempt(window, 2499L))
        assertTrue(gate.mayAttempt(window, 2500L))
        assertEquals(ProfileScrollOutcome.COMPLETED, result(GestureExecutionStatus.COMPLETED, "completed", 2500L))
        assertTrue(gate.mayAttempt(window, 2500L)) // caller retains the one-completed-swipe budget
    }

    @Test
    fun uncertainProfileScrollResultsNeverQualifyAsDefiniteNonExecution() {
        val policy = MomoSayHiProfileDeferredRetryGate.Companion
        assertEquals(ProfileScrollOutcome.UNKNOWN, policy.classifyResult(GestureExecutionStatus.CANCELLED))
        assertEquals(ProfileScrollOutcome.UNKNOWN, policy.classifyResult(GestureExecutionStatus.FAILED))
        assertNull(policy.classifySubmission(GestureSubmission.ACCEPTED, false))
        assertNull(policy.classifySubmission(GestureSubmission.ACCEPTED, true))
        assertEquals(ProfileScrollOutcome.RETRYABLE_NOT_EXECUTED,
            policy.classifySubmission(GestureSubmission.DEFERRED_NOT_READY, false))
        assertEquals(ProfileScrollOutcome.RETRYABLE_NOT_EXECUTED,
            policy.classifySubmission(GestureSubmission.REJECTED, false))
        assertEquals(ProfileScrollOutcome.UNKNOWN,
            policy.classifySubmission(GestureSubmission.REJECTED, true))
    }

    @Test
    fun profileReadAndResolverResultsDistinguishMissingFromExplicitConflict() {
        val verified = ContactRowIdentity("snapshot", "row", "contact", ContactIdentityConfidence.PLATFORM_ID_VERIFIED)
        val missing = MomoSayHiPlatformIdentityReadout(null, MomoSayHiPlatformIdentityStatus.MISSING, 0, "missing")
        val conflict = MomoSayHiPlatformIdentityReadout(null, MomoSayHiPlatformIdentityStatus.AMBIGUOUS, 2, "conflict")
        val unique = MomoSayHiPlatformIdentityReadout("sample-id", MomoSayHiPlatformIdentityStatus.CONFIRMED, 1, "unique")
        assertEquals(MomoIdentityVerificationResult.IDENTITY_RETRYABLE, classifyMomoProfileIdentity(missing, null))
        assertEquals(MomoIdentityVerificationResult.IDENTITY_RETRYABLE, classifyMomoProfileIdentity(unique, null))
        assertEquals(MomoIdentityVerificationResult.IDENTITY_RETRYABLE, classifyMomoProfileIdentity(missing, verified))
        assertEquals(MomoIdentityVerificationResult.IDENTITY_CONFLICT, classifyMomoProfileIdentity(conflict, verified))
        assertEquals(MomoIdentityVerificationResult.IDENTITY_VERIFIED, classifyMomoProfileIdentity(unique, verified))
    }

    @Test
    fun originalRowReturnReceiptIsIndependentOfIdentityResultAndCannotBeConsumedByAnotherRow() {
        var failResolve = true
        val repository = object : ConversationRepository {
            override fun findContactsByIdentityKeyHash(identityKeyHash: String): List<ContactProfile> {
                if (failResolve) error("test resolver unavailable")
                return emptyList()
            }
            override fun upsertContact(profile: ContactProfile) = Unit
            override fun persistMessages(contactId: String, conversationId: String, identityConfidence: String,
                capturedAtMillis: Long, messages: List<ConversationMessageInput>): MessageStoreResult =
                error("identity test must not persist messages")
        }
        val state = MomoInboxIdentityCaptureState(ContactIdentityManager(repository) { "test-contact" })
        val anchor = InboxIdentityRowAnchor(1, listOf(1), "Sample Contact", ScreenRect(0, 0, 100, 100))
        val other = anchor.copy(rowIndex = 2)
        fun begin(id: String?, conflict: Boolean = false): PendingInboxIdentityCapture =
            PendingInboxIdentityCapture(anchor, InboxIdentityCaptureStage.WAITING_LIST_RETURN, 0L, 5000L).apply {
                platformUserId = id
                profileReadCompleted = true
                profileEntryVerified = id != null
                profileIdentityConflict = conflict
                assertNull(state.registerCapture(anchor.opaqueKey(), this) {})
            }
        val retry = begin("sample-id")
        assertEquals(MomoIdentityVerificationResult.IDENTITY_RETRYABLE,
            state.completePendingInboxIdentityBinding(retry, true, {}, returnedToOriginalChat = true))
        assertNull(state.cachedPlatformId(anchor.opaqueKey()))
        assertFalse(state.hasIdentityConflict(anchor.opaqueKey()))
        assertFalse(state.hasReturnReinspection(other.opaqueKey()))
        assertFalse(state.consumeIdentityReturnReinspectionRequest(other.opaqueKey()))
        assertTrue(state.hasReturnReinspection(anchor.opaqueKey()))
        assertTrue(state.consumeIdentityReturnReinspectionRequest(anchor.opaqueKey()))
        assertFalse(state.consumeIdentityReturnReinspectionRequest(anchor.opaqueKey()))
        assertNull(state.checkCaptureAdmission(anchor.opaqueKey()) {})

        failResolve = false
        val success = begin("sample-id")
        assertEquals(MomoIdentityVerificationResult.IDENTITY_VERIFIED,
            state.completePendingInboxIdentityBinding(success, true, {}, returnedToOriginalChat = true))
        assertEquals("sample-id", state.cachedPlatformId(anchor.opaqueKey()))
        assertTrue(state.consumeIdentityReturnReinspectionRequest(anchor.opaqueKey()))
        assertNull(state.completePendingInboxIdentityBinding(retry, true, {}, returnedToOriginalChat = true))

        state.resetForRun()
        val conflict = begin(null, true)
        assertEquals(MomoIdentityVerificationResult.IDENTITY_CONFLICT,
            state.completePendingInboxIdentityBinding(conflict, false, {}, returnedToOriginalChat = true))
        assertNull(state.cachedPlatformId(anchor.opaqueKey()))
        assertTrue(state.hasIdentityConflict(anchor.opaqueKey()))
        assertFalse(state.hasIdentityConflict(other.opaqueKey()))
        assertEquals(ContactIdentityCaptureRequestResult.REJECTED, state.checkCaptureAdmission(anchor.opaqueKey()) {})
        assertTrue(state.consumeIdentityReturnReinspectionRequest(anchor.opaqueKey()))
        assertFalse(state.consumeIdentityReturnReinspectionRequest(anchor.opaqueKey()))
        state.resetForRun()
        assertFalse(state.hasIdentityConflict(anchor.opaqueKey()))
    }

    @Test
    fun rejectedAvatarThenUncertainAvatarAndRejectedProfileSwipeRetainOriginalIdentity() {
        val repository = object : ConversationRepository {
            override fun findContactsByIdentityKeyHash(identityKeyHash: String): List<ContactProfile> = emptyList()
            override fun upsertContact(profile: ContactProfile) = Unit
            override fun persistMessages(contactId: String, conversationId: String, identityConfidence: String,
                capturedAtMillis: Long, messages: List<ConversationMessageInput>): MessageStoreResult =
                error("identity test must not persist messages")
        }
        val state = MomoInboxIdentityCaptureState(ContactIdentityManager(repository) { "test-contact" })
        val anchor = InboxIdentityRowAnchor(1, listOf(1), "Sample Contact", ScreenRect(0, 0, 100, 100))
        val key = anchor.opaqueKey()
        fun begin() = PendingInboxIdentityCapture(anchor, InboxIdentityCaptureStage.AVATAR_TAP_PENDING, 0L, 5000L).apply {
            assertNull(state.registerCapture(key, this) {})
            listOf(MomoAvatarClickTransactionState.AVATAR_PAGE_READING,
                MomoAvatarClickTransactionState.AVATAR_LOCATING,
                MomoAvatarClickTransactionState.AVATAR_IDENTITY_VERIFYING,
                MomoAvatarClickTransactionState.AVATAR_CLICKING).forEach {
                state.transitionAvatarClickState(this, it, "fixture", {})
            }
        }
        val rejected = begin()
        state.applyAvatarGestureResult(rejected, GestureExecutionStatus.REJECTED, {})
        assertNull(state.pendingInboxIdentityCapture)
        assertFalse(state.hasIdentityConflict(key))
        assertFalse(state.hasReturnReinspection(key))
        val retry = begin()
        state.applyAvatarGestureResult(rejected, GestureExecutionStatus.COMPLETED, {})
        assertEquals(InboxIdentityCaptureStage.AVATAR_TAP_PENDING, retry.stage)
        state.applyAvatarGestureResult(retry, GestureExecutionStatus.FAILED, {})
        assertEquals(InboxIdentityCaptureStage.WAITING_PROFILE, retry.stage)
        state.applyAvatarGestureResult(retry, GestureExecutionStatus.REJECTED, {})
        assertTrue(state.pendingInboxIdentityCapture === retry)
        val gate = MomoSayHiProfileDeferredRetryGate(sameWindowProbeDelayMs = 500L)
        assertEquals(ProfileScrollOutcome.RETRYABLE_NOT_EXECUTED,
            gate.settle(MomoSayHiProfileDeferredRetryGate.classifyResult(GestureExecutionStatus.REJECTED), "first", window, 1000L))
        assertFalse(gate.mayAttempt(window, 1499L))
        assertTrue(gate.mayAttempt(window, 1500L))
        assertEquals(ProfileScrollOutcome.COMPLETED,
            gate.settle(MomoSayHiProfileDeferredRetryGate.classifyResult(GestureExecutionStatus.COMPLETED), "second", window, 1500L))
        assertNull(state.cachedPlatformId(key))
        assertFalse(state.hasReturnReinspection(key))
        // Independent source verification and ID read are supplied by the fixture.
        retry.stage = InboxIdentityCaptureStage.WAITING_LIST_RETURN
        retry.platformUserId = "sample-id"
        retry.profileEntryVerified = true
        retry.profileReadCompleted = true
        assertEquals(MomoIdentityVerificationResult.IDENTITY_VERIFIED,
            state.completePendingInboxIdentityBinding(retry, true, {}, returnedToOriginalChat = true))
        assertEquals("sample-id", state.cachedPlatformId(key))
        assertTrue(state.consumeIdentityReturnReinspectionRequest(key))
        assertFalse(state.consumeIdentityReturnReinspectionRequest(key))
    }

    @Test
    fun exhaustedProfileRoundRearmsOnlyWithOriginalFreshSource() {
        val gate = MomoCompletionBackRetryGate(5000L)
        fun admit(key: String?, time: Long, attempts: Int, same: Boolean, forward: Boolean = false) =
            gate.maySubmitProfileBack(key, time, attempts, 2, same, forward)
        assertFalse(admit(null, 1000L, 0, false))
        assertTrue(admit("dialog", 1000L, 0, false))
        gate.onSubmitted(1000L)
        // An independently gone dialog followed by its profile is a forward step.
        assertTrue(admit("profile", 1100L, 1, false, true))
        gate.onSubmitted(1100L)
        assertFalse(admit("profile", 6099L, 2, true))
        assertFalse(admit("profile", 6100L, 2, true))
        assertFalse(admit("other-profile", 6600L, 2, false))
        assertFalse(admit("other-profile", 7100L, 2, false))
        assertFalse(admit("profile", 7600L, 2, true))
        assertTrue(admit("profile", 8100L, 2, true))
        gate.onSubmitted(8100L)
        assertFalse(admit("profile", 8200L, 1, true))
    }

    @Test
    fun submittedBackRequiresSettledIndependentSourceProofBeforeRetry() {
        val gate = MomoCompletionBackRetryGate(5000L)
        gate.onSubmitted(1000L)
        assertFalse(gate.mayRetry("original", 5999L))
        assertFalse(gate.mayRetry("original", 6000L))
        assertFalse(gate.mayRetry(null, 6500L))
        assertFalse(gate.mayRetry("original", 7000L))
        assertFalse(gate.mayRetry("other-window", 7500L))
        assertFalse(gate.mayRetry("original", 8000L))
        assertTrue(gate.mayRetry("original", 8500L))
        gate.onSubmitted(8500L)
        assertFalse(gate.mayRetry("original", 9000L))
        assertFalse(gate.mayRetry("original", 13500L))
        assertTrue(gate.mayRetry("original", 14000L))
        gate.invalidateSamples()
        assertFalse(gate.mayRetry("original", 14500L))
        gate.reset()
        assertFalse(gate.mayRetry("original", 50000L))
    }

    // Focused component protection; the existing golden closure and its assertions remain intact.
    @Test
    fun stablePlatformIdsKeepSameNamedUsersSeparateAndDeduplicateAcrossSnapshots() = ContactSeparationFixture().stablePlatformIdsKeepSameNamedUsersSeparateAndDeduplicateAcrossSnapshots()

    @Test
    fun duplicateNamesAreAmbiguousWithinSnapshotButDoNotCreateDurableNameContacts() = ContactSeparationFixture().duplicateNamesAreAmbiguousWithinSnapshotButDoNotCreateDurableNameContacts()

    private class ContactSeparationFixture {
        fun stablePlatformIdsKeepSameNamedUsersSeparateAndDeduplicateAcrossSnapshots() {
            val repository = FakeRepository()
            var id = 0
            val manager = ContactIdentityManager(repository) { "${++id}" }
            val first = manager.resolveSnapshot(
                "snapshot-1",
                listOf(
                    ContactIdentityObservation("张三", true, platformUserId = "momo-101"),
                    ContactIdentityObservation("张三", true, platformUserId = "momo-202")
                ),
                100L
            )
            assertNotEquals(first[0].contactId, first[1].contactId)
            assertEquals(ContactIdentityConfidence.PLATFORM_ID_VERIFIED, first[0].confidence)
            assertEquals(ContactIdentityConfidence.PLATFORM_ID_VERIFIED, first[1].confidence)

            val second = manager.resolveSnapshot(
                "snapshot-2",
                listOf(
                    ContactIdentityObservation("张三", true, platformUserId = "momo-202"),
                    ContactIdentityObservation("张三", true, platformUserId = "momo-101")
                ),
                200L
            )
            assertEquals(first[1].contactId, second[0].contactId)
            assertEquals(first[0].contactId, second[1].contactId)
            assertEquals(2, repository.contacts.size)
        }

        fun duplicateNamesAreAmbiguousWithinSnapshotButDoNotCreateDurableNameContacts() {
            val repository = FakeRepository()
            var id = 0
            val manager = ContactIdentityManager(repository) { "${++id}" }
            val first = manager.resolveSnapshot(
                "snapshot-1", listOf(ContactIdentityObservation("张三", true)), 100L
            ).single()
            assertEquals(ContactIdentityConfidence.DISPLAY_NAME_PROVISIONAL, first.confidence)
            assertNull(first.contactId)

            val duplicates = manager.resolveSnapshot(
                "snapshot-2",
                listOf(ContactIdentityObservation("张三", true), ContactIdentityObservation("张三", true)),
                200L
            )
            assertEquals(2, duplicates.size)
            assertTrue(duplicates.all { it.contactId == null })
            assertTrue(duplicates.all { it.confidence == ContactIdentityConfidence.AMBIGUOUS_DUPLICATE_NAME })
            assertEquals(0, repository.contacts.size)

            val later = manager.resolveSnapshot(
                "snapshot-3", listOf(ContactIdentityObservation("张三", true)), 300L
            ).single()
            assertNull(later.contactId)
            assertEquals(ContactIdentityConfidence.DISPLAY_NAME_PROVISIONAL, later.confidence)
        }

        private class FakeRepository : ConversationRepository {
            val contacts = LinkedHashMap<String, ContactProfile>()
            override fun findContactsByIdentityKeyHash(identityKeyHash: String) =
                contacts.values.filter { it.identityKeyHash == identityKeyHash }

            override fun upsertContact(profile: ContactProfile) {
                contacts[profile.contactId] = profile
            }

            override fun persistMessages(
                contactId: String,
                conversationId: String,
                identityConfidence: String,
                capturedAtMillis: Long,
                messages: List<ConversationMessageInput>
            ) = MessageStoreResult()

            override fun contactsSnapshot() = contacts.values.toList()
            override fun messagesForContact(contactId: String): List<StoredConversationMessage> = emptyList()
        }
    }

    @Test
    fun formalBodyHasPriorityOverTimestampAndNeedsNoOcrTextToBeAChatRow() = MessageRowOwnershipFixture().formalBodyHasPriorityOverTimestampAndNeedsNoOcrTextToBeAChatRow()

    @Test
    fun ocrEnrichesOnlyMatchingAlreadyClassifiedChatRows() = MessageRowOwnershipFixture().ocrEnrichesOnlyMatchingAlreadyClassifiedChatRows()

    private class MessageRowOwnershipFixture {
        private val bounds = ScreenRect(0, 703, 720, 919)

        private fun node(path: List<Int>, id: String, clazz: String, vararg trail: String) =
            MomoChatMessageLayoutNodeEvidence(id, clazz, path, trail.toList())

        private val root = node(emptyList(), "message_root", "RelativeLayout", "message_root")

        private val body = node(listOf(2, 0, 0), "message_tv_layouttextview", "View",
            "message_root", "message_content_layout", "message_layout_rightcontainer", "message_tv_layouttextview")

        private val avatar = node(listOf(1), "message_iv_avatar_container", "RelativeLayout",
            "message_root", "message_iv_avatar_container")

        private val timestamp = node(listOf(0), "message_tv_timestamp", "TextView",
            "message_root", "message_tv_timestamp")

        fun formalBodyHasPriorityOverTimestampAndNeedsNoOcrTextToBeAChatRow() {
            val row = MomoChatRowCandidatePolicy.classifyCollectedRow(4, bounds,
                listOf(root, body, avatar, timestamp), listOf(body), true)
            assertEquals(ChatMessageRowKind.CHAT_MESSAGE, row.kind)
            assertEquals(ChatMessageRowReason.FORMAL_MESSAGE_BODY, row.reason)
            assertEquals(ChatMessageDirection.INCOMING, row.direction)
            assertEquals(DirectionEvidence.LAYOUT_ID_AND_HIERARCHY, row.directionEvidence)
            assertEquals(ChatMessageType.UNKNOWN, row.contentType)
            assertEquals(MessageContentQuality.UNVERIFIED, row.contentQuality)
            assertEquals(4, row.rowIndex)
        }

        fun ocrEnrichesOnlyMatchingAlreadyClassifiedChatRows() {
            val chat = MomoChatRowCandidatePolicy.classifyCollectedRow(4, bounds,
                listOf(root, body, avatar), listOf(body), true)
            val unknown = chat.copy(rowIndex = 5, kind = ChatMessageRowKind.UNKNOWN,
                reason = ChatMessageRowReason.UNRECOGNIZED_STRUCTURE)
            val notice = ChatMessageRowClassification(6, bounds, ChatMessageRowKind.NON_MESSAGE,
                ChatMessageRowReason.NO_CHAT_MESSAGE_OWNERSHIP)
            val targets = (4..6).map { ChatMessageOcrTarget(it, bounds, bounds, null, null) }
            val messages = (4..6).map { ChatMessage("m$it", ChatMessageDirection.INCOMING,
                ChatMessageType.EMOJI, null, bounds, DirectionEvidence.LAYOUT_ID_AND_HIERARCHY,
                MessageContentQuality.AMBIGUOUS, observationRowIndex = it) }
            val updated = MomoChatRowCandidatePolicy.mergeOcrClassifications(listOf(chat, unknown, notice),
                messages, targets, emptyMap())
            assertEquals(ChatMessageType.EMOJI, updated[0].contentType)
            assertEquals(MessageContentQuality.AMBIGUOUS, updated[0].contentQuality)
            assertEquals(unknown, updated[1])
            assertEquals(notice, updated[2])
            assertEquals(chat, MomoChatRowCandidatePolicy.mergeOcrClassifications(listOf(chat),
                messages.map { it.copy(bounds = ScreenRect(0, 0, 1, 1)) }, targets, emptyMap()).single())
            assertEquals(chat, MomoChatRowCandidatePolicy.mergeOcrClassifications(listOf(chat),
                messages, targets.map { it.copy(classificationOnly = true) }, emptyMap()).single())
            assertEquals(MessageContentQuality.FAILED,
                MomoChatRowCandidatePolicy.mergeOcrClassifications(listOf(chat), emptyList(), targets,
                    mapOf(4 to MessageContentQuality.FAILED)).single().contentQuality)
            val conflicting = MomoChatRowCandidatePolicy.mergeOcrClassifications(listOf(chat),
                messages.map { it.copy(direction = ChatMessageDirection.OUTGOING) }, targets, emptyMap()).single()
            assertEquals(ChatMessageDirection.UNKNOWN, conflicting.direction)
            assertEquals(DirectionEvidence.AMBIGUOUS, conflicting.directionEvidence)
        }
    }
}
