package com.freedom.features.aireply

import com.freedom.core.accessibility.api.ScreenRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import com.freedom.features.aireply.domain.message.*
import com.freedom.features.aireply.PrivateMessagesTaskController
import com.freedom.features.aireply.ReceivedGreetingsTaskController
import com.freedom.features.aireply.ai.AiReplyModelContracts
import com.freedom.features.aireply.ai.ModelContextScope
import com.freedom.features.aireply.ai.VerifiedDraftHistory
import com.freedom.features.conversation.domain.contact.ContactIdentityConfidence
import com.freedom.features.conversation.domain.contact.ContactRowIdentity
import org.junit.Assert.*
import com.freedom.features.aireply.policy.*
import com.freedom.features.aireply.ai.ModelOutputContract
import kotlin.test.assertFailsWith
import com.freedom.core.accessibility.api.NodePath
import com.freedom.core.accessibility.api.NodeTarget
import com.freedom.core.accessibility.api.WindowRef
import org.junit.Assert.assertNotEquals
import com.freedom.features.aireply.ports.*
import com.freedom.features.conversation.domain.contact.ContactIdentityManager
import com.freedom.features.conversation.domain.contact.ContactIdentityObservation
import com.freedom.features.conversation.domain.contact.ContactProfile
import com.freedom.features.conversation.domain.message.ConversationMessageInput
import com.freedom.features.conversation.domain.message.MessageStoreResult
import com.freedom.features.conversation.domain.message.StoredConversationMessage
import com.freedom.features.conversation.ports.ConversationRepository
import com.freedom.features.conversation.*
import com.freedom.features.conversation.domain.contact.*
import com.freedom.features.conversation.domain.message.*
import org.junit.Assert.assertSame
import com.freedom.core.logging.RunDiagnosticInput
import com.freedom.features.aireply.ports.ChatListCandidateSnapshot
import com.freedom.features.aireply.ports.ChatNodeTextSource
import com.freedom.features.aireply.ports.ChatPageKind
import com.freedom.features.aireply.ports.ChatPageSnapshot
import com.freedom.features.aireply.ports.ChatSessionManagementPolicy
import com.freedom.features.aireply.ports.ChatUnreadStatus
import com.freedom.features.aireply.ai.*
import com.freedom.features.aireply.ports.ChatDraftInputPort
import com.freedom.features.aireply.ports.ChatDraftInputTarget
import com.freedom.features.aireply.ports.ChatDraftInputResult
import com.freedom.features.aireply.ports.ChatDraftInputStatus
import com.freedom.features.aireply.ports.ChatDraftSendPort
import java.util.concurrent.Executor
import com.freedom.features.aireply.domain.contact.ContactImageSendStatus
import com.freedom.features.aireply.domain.contact.ContactMessageLedger
import com.freedom.features.aireply.domain.contact.ContactPendingRecoveryAction
import com.freedom.features.aireply.domain.contact.ContactSendRecordStatus
import com.freedom.features.aireply.domain.contact.InMemoryContactMessageLedgerRepository
import com.freedom.features.aireply.domain.message.ChatMessage
import com.freedom.features.aireply.domain.message.ChatMessageBatch
import com.freedom.features.aireply.domain.message.ChatMessageDirection
import com.freedom.features.aireply.domain.message.ChatMessageType
import com.freedom.features.aireply.domain.message.ChatMessageRowClassification
import com.freedom.features.aireply.domain.message.ChatMessageRowKind
import com.freedom.features.aireply.domain.message.ChatMessageRowReason
import com.freedom.features.aireply.domain.message.DirectionEvidence
import com.freedom.features.aireply.domain.message.MessageContentQuality
import com.freedom.features.aireply.domain.message.MessageReadStatus
import com.freedom.core.accessibility.api.GestureFeedbackIntent
import com.freedom.core.accessibility.api.GestureSubmission
import com.freedom.core.accessibility.events.AccessibilityContentChange
import com.freedom.core.accessibility.events.AccessibilityEventEnvelope
import com.freedom.core.accessibility.events.AccessibilityEventType
import com.freedom.core.accessibility.events.AccessibilitySourceSnapshot
import com.freedom.core.accessibility.events.AccessibilityUiSignal
import com.freedom.core.accessibility.events.InputOrigin
import com.freedom.core.accessibility.events.InputOriginDecision
import com.freedom.core.accessibility.events.InputOriginEvidence
import com.freedom.core.accessibility.events.SelfNavigationTransition
import com.freedom.core.accessibility.gesture.GestureCoordinateContext
import com.freedom.core.accessibility.gesture.GestureExecutionContext
import com.freedom.core.accessibility.gesture.GestureExecutionListener
import com.freedom.core.accessibility.gesture.GestureExecutionResult
import com.freedom.core.accessibility.gesture.GestureExecutionStatus
import com.freedom.core.accessibility.gesture.GestureIntent
import com.freedom.core.accessibility.gesture.GestureIntentRequest
import com.freedom.core.accessibility.gesture.GestureKind
import com.freedom.core.accessibility.gesture.VerticalSwipeDirection
import com.freedom.core.runtime.PageObservationCoordinator
import com.freedom.core.runtime.PageRuntimeLifecycle
import com.freedom.core.runtime.PageRuntimeSessionState
import com.freedom.core.runtime.RunMode
import com.freedom.core.runtime.ScheduledTask
import com.freedom.core.runtime.TargetAppReadinessSnapshot
import com.freedom.core.runtime.TargetAppReadinessStatus
import com.freedom.core.runtime.TaskCoordinator
import com.freedom.core.runtime.TaskScheduler
import com.freedom.core.runtime.UiOperationOwnershipCoordinator
import com.freedom.core.runtime.UiWriteAuthorization
import com.freedom.core.runtime.UiWriteScope
import com.freedom.features.aireply.domain.message.ChatMessageOcrTarget
import com.freedom.features.aireply.ports.ChatHeaderNodeDiagnostic
import com.freedom.features.aireply.ports.ChatListUnreadDiagnostics
import com.freedom.features.aireply.ports.ChatMessagePort
import com.freedom.features.aireply.ports.ChatPageNodeEvidence
import com.freedom.features.aireply.ports.ChatPagePort
import com.freedom.features.aireply.ports.ChatRegionSnapshot
import com.freedom.features.aireply.ports.ChatSessionManagementPort
import com.freedom.features.aireply.ports.ContactIdentityCaptureOutcome
import com.freedom.features.aireply.ports.ContactIdentityCaptureRequestResult
import com.freedom.features.aireply.ports.MessageWorkAreaNavigationOutcome
import com.freedom.features.aireply.ports.MomoSayHiTraversalCheckpointRecord
import com.freedom.features.aireply.ports.MomoSayHiTraversalCheckpointRepository
import com.freedom.features.aireply.ports.ObservedPrivateChatIdentityTarget
import com.freedom.features.aireply.ports.PrivateMessagesTraversalCheckpoint
import com.freedom.features.aireply.ports.PrivateMessagesTraversalCheckpointRepository
import com.freedom.features.aireply.ports.ReceivedGreetingsBackResult
import com.freedom.features.aireply.ports.ReceivedGreetingsPageArrivalStatus
import com.freedom.features.aireply.ports.ReceivedGreetingsTraversalStatus
import com.freedom.features.aireply.ports.SessionListNavigationTarget
import com.freedom.features.recovery.RecoveryScheduleRepository
import com.freedom.features.recovery.UnifiedRecoveryTransactionManager
import com.freedom.gesture.api.GestureApi
import com.freedom.features.aireply.application.message.ChatMessageCandidate
import com.freedom.features.aireply.application.message.ChatMessageParser
import com.freedom.features.aireply.domain.message.ChatMessageIdentity
import com.freedom.features.aireply.domain.message.ChatMessageObservationIndex
import com.freedom.core.accessibility.api.*
import com.freedom.core.runtime.*
import com.freedom.features.aireply.policy.AiReplyPolicyRegistry
import com.freedom.features.aireply.policy.PolicyRegistry
import com.freedom.features.aireply.domain.contact.*
import com.freedom.core.accessibility.api.AccessibilityNodeSnapshot
import com.freedom.core.accessibility.api.AccessibilityTreeSnapshot
import com.freedom.core.accessibility.query.*
import org.junit.Assert.assertNotSame
import com.freedom.features.recovery.RecoveryCheckpointRestoreSource
import com.freedom.features.recovery.RecoveryCheckpointVerificationResult
import com.freedom.features.recovery.RecoveryScheduleSnapshot
import com.freedom.features.recovery.RecoveryEventDispatcher
import com.freedom.features.recovery.RecoveryEventIdentity
import com.freedom.features.recovery.RecoveryTransactionEvent
import com.freedom.features.recovery.RecoveryTransactionState
import com.freedom.features.recovery.UnifiedRecoveryTransactionStateMachine
import com.freedom.features.aireply.ports.UnfinishedPrivateSessionDisposition
import com.freedom.features.aireply.domain.message.ChatMessageStructureEvidence
import com.freedom.features.recovery.RecoveryScheduler
import com.freedom.features.aireply.ports.UnfinishedPrivateSession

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

internal class SharedTestMessagePort : ChatMessagePort {
    var ocrReuseInvalidations = 0
    override fun invalidateOcrRecognitionReuse() {
        ocrReuseInvalidations++
    }

    var sendProofReads = 0
    var workerAdmission: (() -> Boolean)? = null
    var confirmedBaselineObservationId: String? = null

    override fun readRecentMessagesForSendConfirmationAsync(
        page: ChatPageSnapshot, limit: Int, isRequestCurrent: () -> Boolean,
        confirmedBaselineObservationId: String?, onResult: (ChatMessageBatch) -> Unit
    ) {
        this.confirmedBaselineObservationId = confirmedBaselineObservationId
        readRecentMessagesForSendConfirmationAsync(page, limit, isRequestCurrent, onResult)
    }

    override fun readRecentMessagesAsync(
        page: ChatPageSnapshot, limit: Int, isRequestCurrent: () -> Boolean,
        onResult: (ChatMessageBatch) -> Unit
    ) {
        workerAdmission = isRequestCurrent
        readRecentMessagesAsync(page, limit, onResult)
    }

    override fun readRecentMessagesForSendConfirmationAsync(
        page: ChatPageSnapshot, limit: Int, isRequestCurrent: () -> Boolean,
        onResult: (ChatMessageBatch) -> Unit
    ) {
        workerAdmission = isRequestCurrent
        readRecentMessagesForSendConfirmationAsync(page, limit, onResult)
    }

    override fun readRecentMessagesForSendConfirmationAsync(
        page: ChatPageSnapshot, limit: Int, onResult: (ChatMessageBatch) -> Unit
    ) {
        sendProofReads++
        readRecentMessagesAsync(page, limit, onResult)
    }

    var synchronousResult: ChatMessageBatch? = null
    var throwOnRead = false
    var pendingCallback: ((ChatMessageBatch) -> Unit)? = null
    val requestedSnapshots = mutableListOf<ChatPageSnapshot>()

    override fun readRecentMessages(page: ChatPageSnapshot, limit: Int): ChatMessageBatch =
        synchronousResult ?: ChatMessageBatch(
            status = MessageReadStatus.EMPTY_CONFIRMED,
            windowSessionKey = null,
            messages = emptyList(),
            scannedRowCount = 0,
            candidateRowCount = 0,
            truncated = false,
            capturedAtMillis = 0L
        )

    override fun readRecentMessagesAsync(
        page: ChatPageSnapshot,
        limit: Int,
        onResult: (ChatMessageBatch) -> Unit
    ) {
        requestedSnapshots += page
        if (throwOnRead) throw IllegalStateException("test adapter failure")
        val immediate = synchronousResult
        if (immediate != null) onResult(immediate) else pendingCallback = onResult
    }
}

class ChatMessageObservationIndexTest {

    @Test
    fun repeatedSnapshotsAreMergedWithinTheSameSessionScope() {
        val index = ChatMessageObservationIndex()
        val message = message("fingerprint-1", "hello")

        index.observe("session-a", batch("window-1", 100L, message))
        val summary = index.observe("session-a", batch("window-2", 200L, message))

        assertEquals(1, summary?.uniqueMessageFingerprintCount)
        assertEquals(2, summary?.observationCount)
        assertEquals(1, summary?.repeatedObservationCount)
        val record = index.snapshot().single()
        assertEquals(100L, record.firstObservedAtMillis)
        assertEquals(200L, record.lastObservedAtMillis)
        assertEquals(2, record.observationCount)
    }

    @Test
    fun identicalMessageFingerprintDoesNotMergeAcrossDifferentSessionScopes() {
        val index = ChatMessageObservationIndex()
        val message = message("fingerprint-1", "hello")

        index.observe("session-a", batch("window-1", 100L, message))
        val summary = index.observe("session-b", batch("window-2", 200L, message))

        assertEquals(2, summary?.sessionCount)
        assertEquals(2, summary?.uniqueMessageFingerprintCount)
        assertEquals(2, summary?.observationCount)
    }

    @Test
    fun verifiedEvidenceCanUpgradeButUnverifiedEvidenceCannotDowngrade() {
        val index = ChatMessageObservationIndex()
        index.observe(
            "session-a",
            batch("window-1", 100L, message("fingerprint-1", "hello", MessageContentQuality.UNVERIFIED))
        )
        index.observe(
            "session-a",
            batch("window-2", 200L, message("fingerprint-1", "hello", MessageContentQuality.VERIFIED))
        )
        val summary = index.observe(
            "session-a",
            batch("window-3", 300L, message("fingerprint-1", "hello", MessageContentQuality.UNVERIFIED))
        )

        assertEquals(MessageContentQuality.VERIFIED, index.snapshot().single().message.contentQuality)
        assertEquals(1, summary?.verifiedTextCount)
        assertEquals(0, summary?.unverifiedTextCount)
        assertEquals(1, summary?.aiInputEligibleCount)
    }

    @Test
    fun validatedAvatarLayoutEvidenceOutranksOlderDirectionEvidence() {
        val index = ChatMessageObservationIndex()
        val first = message("fingerprint-layout", "hello").copy(
            directionEvidence = DirectionEvidence.EXPLICIT_LAYOUT_HINT
        )
        index.observe("session-a", batch("window-1", 100L, first))

        val upgraded = first.copy(directionEvidence = DirectionEvidence.LAYOUT_ID_AND_HIERARCHY)
        index.observe("session-a", batch("window-2", 200L, upgraded))

        val laterGeometry = first.copy(directionEvidence = DirectionEvidence.BUBBLE_AND_AVATAR_GEOMETRY)
        index.observe("session-a", batch("window-3", 300L, laterGeometry))

        assertEquals(
            DirectionEvidence.LAYOUT_ID_AND_HIERARCHY,
            index.snapshot().single().message.directionEvidence
        )
    }

    @Test
    fun blankSessionOrUnvalidatedWindowIsNotAccumulated() {
        val index = ChatMessageObservationIndex()
        val message = message("fingerprint-1", "hello")

        assertNull(index.observe(" ", batch("window-1", 100L, message)))
        index.observe("session-a", batch(null, 200L, message))

        assertTrue(index.snapshot().isEmpty())
        assertEquals(0, index.summary().observationCount)
    }

    @Test
    fun conflictingPayloadUnderTheSameFingerprintIsPreservedAsCollision() {
        val index = ChatMessageObservationIndex()
        index.observe("session-a", batch("window-1", 100L, message("same-id", "first")))
        val summary = index.observe("session-a", batch("window-2", 200L, message("same-id", "second")))

        assertEquals(2, index.snapshot().size)
        assertEquals(1, summary?.uniqueMessageFingerprintCount)
        assertEquals(1, summary?.fingerprintCollisionCount)
        assertTrue(index.snapshot().all { it.fingerprintCollision })
    }

    @Test
    fun multipleConflictingVariantsCountAsOneCollisionGroup() {
        val index = ChatMessageObservationIndex()
        index.observe("session-a", batch("window-1", 100L, message("same-id", "first")))
        index.observe("session-a", batch("window-2", 200L, message("same-id", "second")))
        val summary = index.observe(
            "session-a", batch("window-3", 300L, message("same-id", "third"))
        )

        assertEquals(3, index.snapshot().size)
        assertEquals(1, summary?.fingerprintCollisionCount)
        assertEquals(1, summary?.uniqueMessageFingerprintCount)
    }

    @Test
    fun sameFingerprintWithDifferentPayloadAcrossSessionsIsNotACollision() {
        val index = ChatMessageObservationIndex()
        index.observe("session-a", batch("window-1", 100L, message("same-id", "first")))
        val summary = index.observe(
            "session-b", batch("window-2", 200L, message("same-id", "second"))
        )

        assertEquals(2, index.snapshot().size)
        assertEquals(2, summary?.uniqueMessageFingerprintCount)
        assertEquals(0, summary?.fingerprintCollisionCount)
    }

    @Test
    fun failedTextWithoutRecognizedContentIsIncludedInFailedQualityCount() {
        val index = ChatMessageObservationIndex()
        val failed = message(
            "fingerprint-failed", "", MessageContentQuality.FAILED
        )

        val summary = index.observe("session-a", batch("window-1", 100L, failed))

        assertEquals(1, summary?.failedTextCount)
        assertEquals(0, summary?.aiInputEligibleCount)
    }

    @Test
    fun verifiedTextWithUnknownDirectionIsNotAiInputEligible() {
        val index = ChatMessageObservationIndex()
        val unknownDirection = message(
            "fingerprint-1", "hello", MessageContentQuality.VERIFIED,
            direction = ChatMessageDirection.UNKNOWN
        )

        val summary = index.observe("session-a", batch("window-1", 100L, unknownDirection))

        assertEquals(0, summary?.aiInputEligibleCount)
        assertFalse(index.snapshot().single().message.isAiInputEligible)
    }


    @Test
    fun laterIdentityCollisionRevokesAiEligibilityForEarlierObservations() {
        val index = ChatMessageObservationIndex()
        val verified = message(
            "fingerprint-1", "hello", MessageContentQuality.VERIFIED
        )
        index.observe("same-name-key", batch("window-1", 100L, verified))
        assertEquals(1, index.summary().aiInputEligibleCount)

        index.blockSessionIdentity("same-name-key")

        val record = index.snapshot().single()
        assertTrue(record.sessionIdentityAmbiguous)
        assertFalse(record.aiInputEligible)
        assertEquals(0, index.summary().aiInputEligibleCount)

        index.observe("same-name-key", batch("window-2", 200L, verified))
        assertTrue(index.snapshot().all { it.sessionIdentityAmbiguous })
        assertEquals(0, index.summary().aiInputEligibleCount)
    }

    @Test
    fun identityBlockIsRunLocalAndClearedBetweenRuns() {
        val index = ChatMessageObservationIndex()
        index.blockSessionIdentity("same-name-key")
        index.observe(
            "same-name-key",
            batch("window-1", 100L, message("fingerprint-1", "hello", MessageContentQuality.VERIFIED))
        )
        assertEquals(0, index.summary().aiInputEligibleCount)

        index.clear()
        index.observe(
            "same-name-key",
            batch("window-2", 200L, message("fingerprint-2", "hello", MessageContentQuality.VERIFIED))
        )
        assertEquals(1, index.summary().aiInputEligibleCount)
    }

    @Test
    fun classifiedObservationIndexRejectsAuxiliaryAndConflictingPayloadsBeforeDeduplication() {
        val index = ChatMessageObservationIndex()
        val real = message("real", "hello", MessageContentQuality.VERIFIED).copy(observationRowIndex = 0)
        val auxiliary = message("auxiliary", "card label", MessageContentQuality.VERIFIED).copy(
            observationRowIndex = 1, bounds = ScreenRect(0, 220, 720, 320))
        val conflict = message("conflict", "wrong direction", MessageContentQuality.VERIFIED).copy(
            observationRowIndex = 2, bounds = ScreenRect(0, 320, 720, 420))
        val value = batch("window", 100L, real, auxiliary, conflict).copy(
            rowClassifications = listOf(
                ChatMessageRowClassification(0, real.bounds, ChatMessageRowKind.CHAT_MESSAGE,
                    ChatMessageRowReason.FORMAL_MESSAGE_BODY, direction = ChatMessageDirection.INCOMING),
                ChatMessageRowClassification(1, auxiliary.bounds, ChatMessageRowKind.NON_MESSAGE,
                    ChatMessageRowReason.NO_CHAT_MESSAGE_OWNERSHIP),
                ChatMessageRowClassification(2, conflict.bounds, ChatMessageRowKind.CHAT_MESSAGE,
                    ChatMessageRowReason.FORMAL_MESSAGE_BODY, direction = ChatMessageDirection.OUTGOING)))
        val summary = index.observe("session", value)
        assertEquals(1, summary?.observationCount)
        assertEquals(1, summary?.aiInputEligibleCount)
        assertEquals(real, index.snapshot().single().message)
        val noReal = value.copy(messages = listOf(auxiliary, conflict))
        val untouched = ChatMessageObservationIndex()
        assertEquals(0, untouched.observe("session", noReal)?.sessionCount)
        assertTrue(untouched.snapshot().isEmpty())
    }

    private fun batch(windowKey: String?, capturedAt: Long, vararg messages: ChatMessage) =
        ChatMessageBatch(
            status = MessageReadStatus.SUCCESS,
            windowSessionKey = windowKey,
            messages = messages.toList(),
            scannedRowCount = messages.size,
            candidateRowCount = messages.size,
            truncated = false,
            capturedAtMillis = capturedAt
        )

    private fun message(
        id: String,
        content: String,
        quality: MessageContentQuality = MessageContentQuality.UNVERIFIED,
        direction: ChatMessageDirection = ChatMessageDirection.INCOMING
    ) = ChatMessage(
        id = id,
        direction = direction,
        type = ChatMessageType.TEXT,
        content = content,
        bounds = ScreenRect(0, 100, 720, 220),
        directionEvidence = DirectionEvidence.BUBBLE_AND_AVATAR_GEOMETRY,
        contentQuality = quality
    )
}

class AiReplyBusinessPoliciesTest {
    private val verified = ContactRowIdentity(
        "snapshot", "temporary", "contact-verified", ContactIdentityConfidence.PLATFORM_ID_VERIFIED
    )
    private val provisional = ContactRowIdentity(
        "snapshot", "temporary", null, ContactIdentityConfidence.DISPLAY_NAME_PROVISIONAL
    )
    private val missingId = ContactRowIdentity(
        "snapshot", "temporary", null, ContactIdentityConfidence.PLATFORM_ID_VERIFIED
    )
    private val candidateHistory = VerifiedDraftHistory(
        accountKey = "account", contactId = "contact-verified",
        conversationId = "momo-direct-contact-verified", messages = emptyList()
    )

    @Test fun taskIdentityAndModelContractMatchTheExistingBusinessOwners() {
        assertEquals(ReceivedGreetingsTaskController.TASK_ID, ReceivedGreetingsPolicy.taskId)
        assertEquals(PrivateMessagesTaskController.TASK_ID, PrivateMessagesPolicy.taskId)
        assertEquals(AiReplyModelContracts.currentOutput(), ReceivedGreetingsPolicy.modelContract())
        assertEquals(AiReplyModelContracts.currentOutput(), PrivateMessagesPolicy.modelContract())
    }

    @Test fun receivedGreetingsCannotUseHistoryEvenWithAPlatformVerifiedIdentity() {
        val context = ReceivedGreetingsPolicy.contextPolicy()
        assertEquals(ModelContextScope.CURRENT_WINDOW_ONLY, context.scope)
        assertNull(context.verifiedHistoryIdentity(verified))
        assertNull(context.selectHistory(candidateHistory))
        assertNull(context.selectHistory(null))
    }

    @Test fun privateMessagesOnlyPreloadForARealPlatformVerifiedContact() {
        val context = PrivateMessagesPolicy.contextPolicy()
        assertEquals(ModelContextScope.VERIFIED_HISTORY_WITH_CURRENT_WINDOW, context.scope)
        assertSame(verified, context.verifiedHistoryIdentity(verified))
        assertNull(context.verifiedHistoryIdentity(provisional))
        assertNull(context.verifiedHistoryIdentity(missingId))
        assertNull(context.verifiedHistoryIdentity(null))
    }

    @Test fun privateMessagesPreserveVerifiedHistoryOrCurrentWindowFallback() {
        val context = PrivateMessagesPolicy.contextPolicy()
        assertSame(candidateHistory, context.selectHistory(candidateHistory))
        assertNull(context.selectHistory(null))
    }

    @Test fun bothStrategiesAreDeclarativeAndFailClosedOnWrongTaskOrMissingLease() {
        val policies = listOf(ReceivedGreetingsPolicy, PrivateMessagesPolicy)
        for (policy in policies) {
            assertEquals(
                TaskTriggerDecision.REJECT,
                policy.evaluateTrigger(TaskTriggerEvidence("UNKNOWN", true, true, false))
            )
            assertEquals(
                TaskTriggerDecision.DEFER,
                policy.evaluateTrigger(TaskTriggerEvidence(policy.taskId, true, false, false))
            )
            assertEquals(
                TaskTriggerDecision.DEFER,
                policy.evaluateTrigger(TaskTriggerEvidence(policy.taskId, true, true, true))
            )
            assertEquals(
                TaskTriggerDecision.ELIGIBLE,
                policy.evaluateTrigger(TaskTriggerEvidence(policy.taskId, true, true, false))
            )
            assertEquals(TaskPerceptionConfig(10, 10, true), policy.perceptionConfig())
        }
    }

    @Test fun recoveryDirectivesNeverAuthorizeBlindSendOrReuseOfStaleCallback() {
        for (policy in listOf(ReceivedGreetingsPolicy, PrivateMessagesPolicy)) {
            assertEquals(TaskRecoveryDirective.VERIFY_SEND_WITHOUT_REPLAY,
                policy.recoveryDirective(TaskFailure(TaskFailureCode.SEND_UNCONFIRMED)))
            assertEquals(TaskRecoveryDirective.DROP_STALE_RESULT,
                policy.recoveryDirective(TaskFailure(TaskFailureCode.STALE_CALLBACK)))
            assertEquals(TaskRecoveryDirective.KEEP_EXISTING_RECOVERY_TRANSACTION,
                policy.recoveryDirective(TaskFailure(TaskFailureCode.PAGE_UNKNOWN)))
        }
    }
}

class AiReplyPolicyRegistryTest {
    private val registry: PolicyRegistry = AiReplyPolicyRegistry

    @Test fun resolvesOnlyRegisteredTasksByTheirExactExistingOwnerIds() {
        assertSame(ReceivedGreetingsPolicy, registry.resolve(ReceivedGreetingsTaskController.TASK_ID))
        assertSame(PrivateMessagesPolicy, registry.resolve(PrivateMessagesTaskController.TASK_ID))
        assertNotSame(registry.resolve(ReceivedGreetingsTaskController.TASK_ID),
            registry.resolve(PrivateMessagesTaskController.TASK_ID))
        for (unknown in listOf("", "UNKNOWN", "AI_REPLY", "AI_REPLY_PRIVATE_MESSAGES ",
                "AI_REPLY_RECEIVED_GREETINGS ", "AI_REPLY_ACCOUNT_BROWSE")) {
            assertNull(unknown, registry.resolve(unknown))
        }
    }

    @Test fun registryPreservesExistingModelContractAndHistoryBoundaries() {
        val greeting = registry.resolve(ReceivedGreetingsTaskController.TASK_ID)!!
        val privateMessage = registry.resolve(PrivateMessagesTaskController.TASK_ID)!!
        assertEquals(AiReplyModelContracts.currentOutput(), greeting.modelContract())
        assertEquals(AiReplyModelContracts.currentOutput(), privateMessage.modelContract())
        assertNull(greeting.contextPolicy().verifiedHistoryIdentity(null))
        assertNull(greeting.contextPolicy().selectHistory(null))
    }
}

class ConversationFilterPolicyTest {
    @Test fun defaultIsZeroAndDoesNotRequireActivityEvidence() {
        val settings = ConversationFilterSettings()
        assertEquals(0, settings.maxLastActiveMinutes)
        assertFalse(settings.hasEnabledConditions)
        assertEquals(ConversationFilterResult.ALLOW,
            ConversationFilterPolicy.evaluate(settings, ConversationFilterEvidence()).result)
        assertEquals(ConversationFilterResult.ALLOW,
            ConversationFilterPolicy.evaluate(settings, ConversationFilterEvidence(lastActiveMinutes = 960L)).result)
    }

    @Test fun explicitSixtyMinuteThresholdIsInclusive() {
        val settings = ConversationFilterSettings(maxLastActiveMinutes = 60)
        assertEquals(60, settings.maxLastActiveMinutes)
        for (minutes in listOf(0L, 1L, 38L, 60L)) {
            assertEquals(ConversationFilterResult.ALLOW,
                ConversationFilterPolicy.evaluate(settings, ConversationFilterEvidence(lastActiveMinutes = minutes)).result)
        }
        assertEquals(ConversationFilterResult.EXCLUDE,
            ConversationFilterPolicy.evaluate(settings, ConversationFilterEvidence(lastActiveMinutes = 61)).result)
        assertEquals(ConversationFilterResult.UNKNOWN,
            ConversationFilterPolicy.evaluate(settings, ConversationFilterEvidence()).result)
    }

    @Test fun threeHourThresholdIsInclusiveAndIndependentOfOtherConditions() {
        val settings = ConversationFilterSettings(maxLastActiveMinutes = 180)
        for (minutes in listOf(0L, 10L, 52L, 120L, 179L, 180L)) {
            assertEquals(ConversationFilterResult.ALLOW,
                ConversationFilterPolicy.evaluate(settings, ConversationFilterEvidence(lastActiveMinutes = minutes)).result)
        }
        for (minutes in listOf(181L, 240L, 960L)) {
            assertEquals(ConversationFilterResult.EXCLUDE,
                ConversationFilterPolicy.evaluate(settings, ConversationFilterEvidence(lastActiveMinutes = minutes)).result)
        }
        assertEquals(ConversationFilterResult.UNKNOWN,
            ConversationFilterPolicy.evaluate(settings, ConversationFilterEvidence()).result)
    }

    @Test fun oneMinuteAndDisabledFilters() {
        val settings = ConversationFilterSettings(maxLastActiveMinutes = 1)
        for (minutes in listOf(0L, 1L)) {
            assertEquals(ConversationFilterResult.ALLOW,
                ConversationFilterPolicy.evaluate(settings, ConversationFilterEvidence(lastActiveMinutes = minutes)).result)
        }
        assertEquals(ConversationFilterResult.EXCLUDE,
            ConversationFilterPolicy.evaluate(settings, ConversationFilterEvidence(lastActiveMinutes = 2)).result)
        assertEquals(ConversationFilterResult.ALLOW,
            ConversationFilterPolicy.evaluate(ConversationFilterSettings(maxLastActiveMinutes = 0), ConversationFilterEvidence()).result)
    }

    @Test fun explicitExclusionTakesPriorityOverMissingEvidence() {
        val settings = ConversationFilterSettings(maxDistanceKm = 10, minAge = 25, maxAge = 40)
        assertEquals(ConversationFilterReason.DISTANCE_EXCEEDED,
            ConversationFilterPolicy.evaluate(settings, ConversationFilterEvidence(distanceKm = 10.01)).reason)
        assertEquals(ConversationFilterReason.AGE_BELOW_MINIMUM,
            ConversationFilterPolicy.evaluate(settings, ConversationFilterEvidence(age = 24)).reason)
        assertEquals(ConversationFilterReason.AGE_ABOVE_MAXIMUM,
            ConversationFilterPolicy.evaluate(settings, ConversationFilterEvidence(age = 41)).reason)
        assertEquals(ConversationFilterResult.ALLOW,
            ConversationFilterPolicy.evaluate(settings, ConversationFilterEvidence(60, 10.0, 25)).result)
        assertEquals(ConversationFilterResult.ALLOW,
            ConversationFilterPolicy.evaluate(settings, ConversationFilterEvidence(60, 10.0, 40)).result)
        assertEquals(ConversationFilterResult.UNKNOWN,
            ConversationFilterPolicy.evaluate(settings, ConversationFilterEvidence(60, null, 30)).result)
    }

    @Test fun invalidSettingsAndEvidenceNeverSilentlyAllow() {
        assertEquals(ConversationFilterReason.INVALID_SETTINGS,
            ConversationFilterPolicy.evaluate(ConversationFilterSettings(minAge = 40, maxAge = 25), ConversationFilterEvidence()).reason)
        assertEquals(ConversationFilterResult.UNKNOWN,
            ConversationFilterPolicy.evaluate(ConversationFilterSettings(0, 1), ConversationFilterEvidence(distanceKm = Double.NaN)).result)
        assertEquals(ConversationFilterResult.UNKNOWN,
            ConversationFilterPolicy.evaluate(ConversationFilterSettings(0, minAge = 18), ConversationFilterEvidence(age = 0)).result)
    }
    @Test fun profileEvidenceFillsOnlyMissingFieldsAndCombinedPolicyStaysInclusive() {
        val profile = ConversationFilterEvidence(lastActiveMinutes = 60, age = 30)
        val returnedRow = ConversationFilterEvidence(distanceKm = 10.0, age = 99)
        val evidence = profile.supplementedBy(returnedRow)
        assertEquals(ConversationFilterEvidence(60, 10.0, 30), evidence)
        assertEquals(ConversationFilterResult.ALLOW,
            ConversationFilterPolicy.evaluate(ConversationFilterSettings(60, 10, 25, 40), evidence).result)
        assertEquals(ConversationFilterResult.UNKNOWN,
            ConversationFilterPolicy.evaluate(ConversationFilterSettings(maxLastActiveMinutes = 60), returnedRow).result)
        assertFalse(ConversationFilterSettings(maxLastActiveMinutes = 0).hasEnabledConditions)
        assertTrue(ConversationFilterSettings(maxLastActiveMinutes = 0, minAge = 18).hasEnabledConditions)
        assertTrue(ConversationFilterSettings(maxLastActiveMinutes = -1).hasEnabledConditions)
    }

}

class TaskPolicyContractTest {
    private val greetings = object : TaskPolicy {
        override val taskId = "AI_REPLY_RECEIVED_GREETINGS"
        override fun evaluateTrigger(evidence: TaskTriggerEvidence): TaskTriggerDecision =
            if (evidence.taskId == taskId && evidence.pageConfirmed &&
                evidence.taskLeaseCurrent && !evidence.recoveryPending
            ) TaskTriggerDecision.ELIGIBLE else TaskTriggerDecision.DEFER

        override fun perceptionConfig() = TaskPerceptionConfig(20, 10, true)
        override fun contextPolicy() = ContextPolicy(ModelContextScope.CURRENT_WINDOW_ONLY)
        override fun modelContract() = ModelOutputContract("ai_reply_decision", """{"type":"object"}""")
        override fun recoveryDirective(failure: TaskFailure): TaskRecoveryDirective = when (failure.code) {
            TaskFailureCode.SEND_UNCONFIRMED -> TaskRecoveryDirective.VERIFY_SEND_WITHOUT_REPLAY
            TaskFailureCode.STALE_CALLBACK -> TaskRecoveryDirective.DROP_STALE_RESULT
            else -> TaskRecoveryDirective.KEEP_EXISTING_RECOVERY_TRANSACTION
        }
    }

    @Test fun unknownTaskDoesNotImplicitlyResolveToGreetings() {
        val registry = object : PolicyRegistry {
            override fun resolve(taskId: String): TaskPolicy? =
                greetings.takeIf { it.taskId == taskId }
        }
        assertEquals(greetings, registry.resolve("AI_REPLY_RECEIVED_GREETINGS"))
        assertNull(registry.resolve("AI_REPLY_PRIVATE_MESSAGES"))
        assertNull(registry.resolve("UNKNOWN_TASK"))
    }

    @Test fun policyExpressesIndependentContextAndAdvisoryRecovery() {
        assertEquals(ModelContextScope.CURRENT_WINDOW_ONLY, greetings.contextPolicy().scope)
        assertEquals(TaskTriggerDecision.DEFER, greetings.evaluateTrigger(
            TaskTriggerEvidence(greetings.taskId, pageConfirmed = true,
                taskLeaseCurrent = false, recoveryPending = false)
        ))
        assertEquals(TaskRecoveryDirective.VERIFY_SEND_WITHOUT_REPLAY,
            greetings.recoveryDirective(TaskFailure(TaskFailureCode.SEND_UNCONFIRMED)))
        assertEquals(TaskRecoveryDirective.DROP_STALE_RESULT,
            greetings.recoveryDirective(TaskFailure(TaskFailureCode.STALE_CALLBACK)))
    }

    @Test fun perceptionLimitsAndTaskIdentityRequireValidValues() {
        assertFailsWith<IllegalArgumentException> { TaskPerceptionConfig(0, 10, true) }
        assertFailsWith<IllegalArgumentException> { TaskPerceptionConfig(20, 0, true) }
        assertFailsWith<IllegalArgumentException> {
            TaskTriggerEvidence("", pageConfirmed = true,
                taskLeaseCurrent = true, recoveryPending = false)
        }
    }
}

class ChatPageSnapshotFingerprintTest {
    private fun detail(
        activity: String,
        windowId: Int = 21,
        generation: Long = 7L,
        title: String = "与某人对话",
        nodeCount: Int = 80,
        messageCount: Int = 0
    ): ChatPageSnapshot {
        val window = WindowRef("com.immomo.momo", activity, generation, windowId)
        return ChatPageSnapshot(
            packageName = "com.immomo.momo",
            activityClass = activity,
            pageKind = ChatPageKind.CHAT_DETAIL_CANDIDATE,
            scannedNodeCount = nodeCount,
            editableInputCount = 1,
            messageListCount = messageCount,
            sendActionCount = 0,
            messageRelatedViewIdCount = messageCount,
            hasChatTab = true,
            messageListTarget = NodeTarget(window, NodePath(listOf(1, 2))),
            inputFieldTarget = NodeTarget(window, NodePath(listOf(1, 3))),
            chatTitleText = title,
            windowGeneration = generation
        )
    }

    @Test fun chatDetailStructuralPageKeyIgnoresActivityAndVolatileConversationPayload() {
        val first = detail("com.immomo.momo.message.activity.ChatActivity")
        val changed = detail(
            activity = "com.immomo.momo.luaview.LuaViewActivity",
            title = "与某人对话",
            nodeCount = 211,
            messageCount = 7
        )
        assertEquals(first.structuralPageKey(), changed.structuralPageKey())
        assertEquals(first.stableKey(), changed.stableKey())
        assertTrue(first.hasSameWindowIdentity(changed))
    }

    @Test fun differentConversationTitleChangesSessionKeyButNotStructuralPageIdentity() {
        val first = detail("A", title = "与某人对话")
        val second = detail("A", title = "与另一个人对话")
        assertEquals(first.structuralPageKey(), second.structuralPageKey())
        assertNotEquals(first.conversationIdentityKey(), second.conversationIdentityKey())
        assertNotEquals(first.stableKey(), second.stableKey())
    }

    @Test fun conversationIdentityRequiresTheObservedChatHeaderPattern() {
        assertEquals(null, detail("A", title = "陌陌首页").conversationIdentityKey())
    }

    @Test fun chatDetailCannotProduceWindowIdentityWithoutCurrentWindowId() {
        assertEquals(null, detail("A", windowId = -1).windowIdentityKey())
    }

    @Test fun chatDetailStableKeyChangesWhenWindowIdentityChanges() {
        val first = detail("A")
        assertNotEquals(first.stableKey(), detail("B", windowId = 22).stableKey())
        assertNotEquals(first.stableKey(), detail("B", generation = 8L).stableKey())
    }

    private fun inbox(activity: String, windowId: Int = 21, generation: Long = 7L, rowCount: Int = 2): ChatPageSnapshot {
        val window = WindowRef("com.immomo.momo", activity, generation, windowId)
        val target = NodeTarget(window, NodePath(listOf(0, 1, 2)))
        return ChatPageSnapshot(
            packageName = "com.immomo.momo",
            activityClass = activity,
            pageKind = ChatPageKind.CHAT_LIST,
            scannedNodeCount = 100 + rowCount,
            editableInputCount = 0,
            messageListCount = rowCount,
            sendActionCount = 0,
            messageRelatedViewIdCount = rowCount,
            hasChatTab = true,
            messageListTarget = null,
            inputFieldTarget = null,
            chatListViewport = ScreenRect(0, 180, 720, 1450),
            screenBounds = ScreenRect(0, 0, 720, 1600),
            sessionListNavigationTarget = SessionListNavigationTarget(target, ScreenRect(600, 1380, 700, 1490)),
            windowGeneration = generation
        )
    }

    @Test fun inboxCanDeriveWindowIdentityFromFreshRowWhenPageAnchorsAreUnavailable() {
        val rowWindow = WindowRef("com.immomo.momo", "A", 7L, 21)
        val row = ChatListCandidateSnapshot(
            rowIndex = 0,
            rowTarget = NodeTarget(rowWindow, NodePath(listOf(0, 1))),
            rowBounds = ScreenRect(0, 180, 720, 320),
            rowVisibleToUser = true,
            intersectsViewport = true,
            fullyInsideViewport = true,
            rowBoundsValid = true,
            avatarBounds = null,
            avatarPath = null,
            nameText = "Contact",
            nameSource = ChatNodeTextSource.NODE_TEXT,
            nameNodePath = null,
            nameBounds = null,
            nameNodeVisibleToUser = true,
            nameBoundsIntersectViewport = true,
            nameBoundsFullyInsideViewport = true,
            nameBoundsValid = true,
            previewText = null,
            previewSource = ChatNodeTextSource.NONE,
            previewNodePath = null,
            previewBounds = null,
            previewNodeVisibleToUser = false,
            previewBoundsIntersectViewport = false,
            previewBoundsFullyInsideViewport = false,
            previewBoundsValid = false,
            timestampText = null,
            timestampSource = ChatNodeTextSource.NONE,
            timestampNodePath = null,
            timestampBounds = null,
            timestampNodeVisibleToUser = false
        )
        val snapshot = inbox("A").copy(
            messageListTarget = null,
            sessionListNavigationTarget = null,
            chatListCandidates = listOf(row)
        )
        assertEquals("com.immomo.momo|windowId=21|generation=7", snapshot.windowIdentityKey())
        assertEquals(null, snapshot.copy(chatListCandidates = emptyList()).windowIdentityKey())
        assertEquals(null, snapshot.copy(chatListCandidates = listOf(row)).copy(
            packageName = "other.package"
        ).windowIdentityKey())
        assertEquals(null, snapshot.copy(windowGeneration = 8L).windowIdentityKey())
    }

    @Test fun inboxStableKeyIgnoresActivityAndVolatileSessionRows() {
        assertEquals(inbox("A").stableKey(), inbox("DifferentActivity", rowCount = 5).stableKey())
    }

    @Test fun inboxStableKeyStillBindsWindowGenerationAndViewport() {
        val first = inbox("A")
        assertNotEquals(first.stableKey(), inbox("A", windowId = 22).stableKey())
        assertNotEquals(first.stableKey(), inbox("A", generation = 8L).stableKey())
        val changedViewport = first.copy(chatListViewport = ScreenRect(0, 200, 720, 1450))
        assertNotEquals(first.stableKey(), changedViewport.stableKey())
    }
}

class ChatPageSnapshotNavigationStructureTest {
    @Test
    fun volatileListRowChangesDoNotChangeNavigationStructureKey() {
        val before = snapshot(
            listOf(
                node(path = "0", insideList = false, bounds = ScreenRect(0, 0, 720, 1600)),
                node(path = "0/2", insideList = true, bounds = ScreenRect(0, 200, 720, 340), textLength = 8)
            )
        )
        val after = snapshot(
            listOf(
                node(path = "0", insideList = false, bounds = ScreenRect(0, 0, 720, 1600)),
                node(path = "0/2", insideList = true, bounds = ScreenRect(0, 200, 720, 360), textLength = 42)
            )
        )

        assertEquals(before.navigationStructureKey(), after.navigationStructureKey())
    }

    @Test
    fun stableNavigationNodeGeometryChangeChangesStructureKey() {
        val before = snapshot(listOf(node("0/1", false, ScreenRect(0, 1400, 720, 1500))))
        val after = snapshot(listOf(node("0/1", false, ScreenRect(0, 1380, 720, 1500))))

        assertNotEquals(before.navigationStructureKey(), after.navigationStructureKey())
    }

    private fun snapshot(evidence: List<ChatPageNodeEvidence>) = ChatPageSnapshot(
        packageName = "com.immomo.momo",
        activityClass = "com.immomo.momo.maintab.MaintabActivity",
        pageKind = ChatPageKind.CHAT_LIST,
        scannedNodeCount = evidence.size,
        editableInputCount = 0,
        messageListCount = 1,
        sendActionCount = 0,
        messageRelatedViewIdCount = 1,
        hasChatTab = true,
        messageListTarget = null,
        inputFieldTarget = null,
        structureEvidence = evidence,
        chatListViewport = ScreenRect(0, 120, 720, 1450),
        screenBounds = ScreenRect(0, 0, 720, 1600)
    )

    private fun node(
        path: String,
        insideList: Boolean,
        bounds: ScreenRect,
        textLength: Int = 0
    ) = ChatPageNodeEvidence(
        path = path,
        className = if (insideList) "android.widget.TextView" else "androidx.recyclerview.widget.RecyclerView",
        viewId = if (insideList) "row_title" else "message_list",
        left = bounds.left,
        top = bounds.top,
        right = bounds.right,
        bottom = bounds.bottom,
        childCount = if (insideList) 0 else 3,
        isEditable = false,
        isScrollable = !insideList,
        isClickable = insideList,
        hasText = textLength > 0,
        insideListCandidate = insideList,
        depth = if (insideList) 2 else 1,
        parentPath = if (insideList) "0/1" else "0",
        isVisibleToUser = true,
        isListProbeRoot = !insideList,
        textLength = textLength,
        boundsValid = true
    )
}

class ChatSessionManagementPolicyTest {
    private fun candidate(
        rowIndex: Int,
        name: String,
        preview: String = "preview",
        fullyInside: Boolean = true,
        rowValid: Boolean = true,
        nameBoundsValid: Boolean = true,
        selectionClass: String = "PRIVATE_CHAT",
        selectionReason: String = "TEST",
        rowTop: Int = rowIndex * 100,
        unreadStatus: ChatUnreadStatus = ChatUnreadStatus.UNREAD
    ) = ChatListCandidateSnapshot(
        rowIndex = rowIndex,
        rowTarget = NodeTarget(WindowRef("com.immomo.momo", "Main", 1), NodePath(listOf(rowIndex))),
        rowBounds = ScreenRect(0, rowTop, 720, rowTop + 90),
        rowVisibleToUser = false,
        intersectsViewport = true,
        fullyInsideViewport = fullyInside,
        rowBoundsValid = rowValid,
        avatarBounds = null,
        avatarPath = null,
        nameText = name,
        nameSource = ChatNodeTextSource.NODE_TEXT,
        nameNodePath = NodePath(listOf(rowIndex, 0)),
        nameBounds = ScreenRect(100, rowTop, 300, rowTop + 30),
        nameNodeVisibleToUser = false,
        nameBoundsIntersectViewport = true,
        nameBoundsFullyInsideViewport = true,
        nameBoundsValid = nameBoundsValid,
        previewText = preview,
        previewSource = ChatNodeTextSource.NODE_TEXT,
        previewNodePath = null,
        previewBounds = ScreenRect(100, rowTop + 35, 600, rowTop + 70),
        previewNodeVisibleToUser = false,
        previewBoundsIntersectViewport = true,
        previewBoundsFullyInsideViewport = true,
        previewBoundsValid = true,
        timestampText = "10:20",
        timestampSource = ChatNodeTextSource.NODE_TEXT,
        timestampNodePath = null,
        timestampBounds = null,
        timestampNodeVisibleToUser = false,
        selectionClass = selectionClass,
        selectionReason = selectionReason,
        unreadStatus = unreadStatus
    )

    @Test
    fun selectsBottommostEligibleUnattemptedCandidate() {
        val bottom = candidate(1, "B")
        val top = candidate(0, "A")
        assertEquals(bottom, ChatSessionManagementPolicy.selectNext(listOf(top, bottom), emptySet()))
        assertEquals(top, ChatSessionManagementPolicy.selectNext(
            listOf(bottom, top), setOf(ChatSessionManagementPolicy.stableSessionKey(bottom))
        ))
    }

    @Test
    fun physicalScreenPositionWinsOverAccessibilityChildIndex() {
        val childIndexZeroAtBottom = candidate(0, "Bottom", rowTop = 900)
        val childIndexNineAtTop = candidate(9, "Top", rowTop = 100)
        assertEquals(
            listOf(childIndexZeroAtBottom, childIndexNineAtTop),
            ChatSessionManagementPolicy.orderBottomToTop(listOf(childIndexNineAtTop, childIndexZeroAtBottom))
        )
        assertEquals(
            childIndexZeroAtBottom,
            ChatSessionManagementPolicy.selectNext(listOf(childIndexNineAtTop, childIndexZeroAtBottom), emptySet())
        )
    }

    @Test
    fun onlyConfirmedUnreadRowsAreSelectedAndRemainBottomToTop() {
        val bottomUnknown = candidate(
            2, "Unknown bottom", rowTop = 900, unreadStatus = ChatUnreadStatus.UNKNOWN
        )
        val topUnread = candidate(1, "Unread top", rowTop = 100, unreadStatus = ChatUnreadStatus.UNREAD)
        val bottomUnread = candidate(3, "Unread bottom", rowTop = 700, unreadStatus = ChatUnreadStatus.UNREAD)
        val read = candidate(4, "Read", rowTop = 1100, unreadStatus = ChatUnreadStatus.READ)
        val candidates = listOf(read, bottomUnknown, topUnread, bottomUnread)

        assertEquals(
            bottomUnread,
            ChatSessionManagementPolicy.selectNext(candidates, emptySet())
        )
        assertEquals(
            topUnread,
            ChatSessionManagementPolicy.selectNext(
                candidates, setOf(ChatSessionManagementPolicy.stableSessionKey(bottomUnread))
            )
        )
        assertNull(ChatSessionManagementPolicy.selectNext(listOf(read, bottomUnknown), emptySet()))
    }

    @Test
    fun unknownUnreadStateNeverQualifiesAsClickPermission() {
        val unknownBottom = candidate(8, "Unknown bottom", rowTop = 1200, unreadStatus = ChatUnreadStatus.UNKNOWN)
        val confirmedUnreadTop = candidate(2, "Unread top", rowTop = 300, unreadStatus = ChatUnreadStatus.UNREAD)

        assertEquals(
            confirmedUnreadTop,
            ChatSessionManagementPolicy.selectNext(listOf(unknownBottom, confirmedUnreadTop), emptySet())
        )
        assertNull(ChatSessionManagementPolicy.selectNext(listOf(unknownBottom), emptySet()))
    }

    @Test
    fun partiallyVisiblePreviewBlocksClickEvenWhenRowAndNameAppearValid() {
        val clippedPreview = candidate(0, "Clipped preview").let {
            ChatListCandidateSnapshot(
                rowIndex = it.rowIndex,
                rowTarget = it.rowTarget,
                rowBounds = it.rowBounds,
                rowVisibleToUser = it.rowVisibleToUser,
                intersectsViewport = it.intersectsViewport,
                fullyInsideViewport = it.fullyInsideViewport,
                rowBoundsValid = it.rowBoundsValid,
                avatarBounds = it.avatarBounds,
                avatarPath = it.avatarPath,
                nameText = it.nameText,
                nameSource = it.nameSource,
                nameNodePath = it.nameNodePath,
                nameBounds = it.nameBounds,
                nameNodeVisibleToUser = it.nameNodeVisibleToUser,
                nameBoundsIntersectViewport = it.nameBoundsIntersectViewport,
                nameBoundsFullyInsideViewport = it.nameBoundsFullyInsideViewport,
                nameBoundsValid = it.nameBoundsValid,
                previewText = it.previewText,
                previewSource = it.previewSource,
                previewNodePath = it.previewNodePath,
                previewBounds = ScreenRect(100, 450, 600, 510),
                previewNodeVisibleToUser = it.previewNodeVisibleToUser,
                previewBoundsIntersectViewport = true,
                previewBoundsFullyInsideViewport = false,
                previewBoundsValid = true,
                timestampText = it.timestampText,
                timestampSource = it.timestampSource,
                timestampNodePath = it.timestampNodePath,
                timestampBounds = it.timestampBounds,
                timestampNodeVisibleToUser = it.timestampNodeVisibleToUser,
                unreadStatus = ChatUnreadStatus.UNREAD
            )
        }
        assertFalse(ChatSessionManagementPolicy.isEligible(clippedPreview))
        assertNull(ChatSessionManagementPolicy.selectNext(listOf(clippedPreview), emptySet()))
    }

    @Test
    fun rejectsPartialOrInvalidRows() {
        assertFalse(ChatSessionManagementPolicy.isEligible(candidate(0, "partial", fullyInside = false)))
        assertFalse(ChatSessionManagementPolicy.isEligible(candidate(0, "bad", rowValid = false)))
        assertFalse(ChatSessionManagementPolicy.isEligible(candidate(0, "bad-name", nameBoundsValid = false)))
        assertNull(ChatSessionManagementPolicy.selectNext(
            listOf(candidate(0, "partial", fullyInside = false)), emptySet()
        ))
    }

    @Test
    fun systemAndUnclassifiedRowsAreNotEligibleForNavigation() {
        val system = candidate(0, "订阅内容", selectionClass = "SYSTEM_ENTRY")
        val unknown = candidate(1, "收到的招呼", selectionClass = "UNCLASSIFIED")
        assertFalse(ChatSessionManagementPolicy.isEligible(system))
        assertFalse(ChatSessionManagementPolicy.isEligible(unknown))
        assertNull(ChatSessionManagementPolicy.selectNext(listOf(system, unknown), emptySet()))
    }

    @Test
    fun systemEntryUnreadAndUnknownBadgesNeverEnterPrivateChatEligibility() {
        val systemUnread = candidate(
            0, "谁看过我", selectionClass = "SYSTEM_ENTRY", unreadStatus = ChatUnreadStatus.UNREAD
        )
        val systemUnknown = candidate(
            1, "猜你喜欢", selectionClass = "SYSTEM_ENTRY", unreadStatus = ChatUnreadStatus.UNKNOWN
        )
        val otherSystem = candidate(
            2, "超级抢车位", selectionClass = "SYSTEM_ENTRY", unreadStatus = ChatUnreadStatus.UNREAD
        )

        listOf(systemUnread, systemUnknown, otherSystem).forEach {
            assertFalse(ChatSessionManagementPolicy.isEligible(it))
        }
        assertNull(ChatSessionManagementPolicy.selectNext(
            listOf(systemUnread, systemUnknown, otherSystem), emptySet()
        ))
    }

    @Test
    fun normalizesCompatibilityWhitespaceAndInvisibleFormattingWithoutDroppingVisibleSymbols() {
        assertEquals(
            "alice 😊",
            ChatSessionManagementPolicy.normalizeSessionTitle("Ａｌｉｃｅ\u200B　😊\uFE0F")
        )
        assertEquals(
            ChatSessionManagementPolicy.normalizeSessionTitle("Ａｌｉｃｅ\u200B　😊\uFE0F"),
            ChatSessionManagementPolicy.normalizeSessionTitle("Alice 😊")
        )
    }

    @Test
    fun sessionKeyUsesSameConservativeTitleNormalizationAsHeaderValidation() {
        assertEquals(
            ChatSessionManagementPolicy.stableSessionKey(candidate(0, "Ａｌｉｃｅ\u200B　😊\uFE0F")),
            ChatSessionManagementPolicy.stableSessionKey(candidate(0, "Alice 😊"))
        )
        assertFalse(
            ChatSessionManagementPolicy.normalizeSessionTitle("Alice 😊") ==
                ChatSessionManagementPolicy.normalizeSessionTitle("Alice 😃")
        )
    }

    @Test
    fun verifiedPlatformIdentityOverridesNicknameForCrossSnapshotSessionKeys() {
        val firstSnapshot = candidate(0, "张三").apply {
            contactIdentity = ContactRowIdentity(
                snapshotId = "snapshot-1", temporaryUserId = "snapshot-1-U001",
                contactId = "contact-platform-101",
                confidence = ContactIdentityConfidence.PLATFORM_ID_VERIFIED
            )
        }
        val samePersonLater = candidate(2, "张三").apply {
            contactIdentity = ContactRowIdentity(
                snapshotId = "snapshot-2", temporaryUserId = "snapshot-2-U003",
                contactId = "contact-platform-101",
                confidence = ContactIdentityConfidence.PLATFORM_ID_VERIFIED
            )
        }
        val otherPersonSameNickname = candidate(3, "张三").apply {
            contactIdentity = ContactRowIdentity(
                snapshotId = "snapshot-2", temporaryUserId = "snapshot-2-U004",
                contactId = "contact-platform-202",
                confidence = ContactIdentityConfidence.PLATFORM_ID_VERIFIED
            )
        }

        assertEquals(
            ChatSessionManagementPolicy.stableSessionKey(firstSnapshot),
            ChatSessionManagementPolicy.stableSessionKey(samePersonLater)
        )
        assertNotEquals(
            ChatSessionManagementPolicy.stableSessionKey(firstSnapshot),
            ChatSessionManagementPolicy.stableSessionKey(otherPersonSameNickname)
        )
        assertEquals(
            ChatSessionManagementPolicy.stableSessionKey(firstSnapshot),
            ChatSessionManagementPolicy.stableSessionKeyForVerifiedContact("contact-platform-101")
        )
        assertTrue(ChatSessionManagementPolicy.stableSessionKeyForVerifiedContact(" ").isEmpty())
    }

    @Test
    fun titleHashKeyMatchesCandidateKeyWithoutExposingTheDisplayName() {
        val candidateKey = ChatSessionManagementPolicy.stableSessionKey(candidate(0, "Ａｌｉｃｅ\u200B 😊"))
        val titleKey = ChatSessionManagementPolicy.stableSessionKeyForTitle("Alice 😊")
        assertEquals(candidateKey, titleKey)
        assertTrue(titleKey.isNotBlank())
        assertTrue(ChatSessionManagementPolicy.stableSessionKeyForTitle(" ").isEmpty())
        assertFalse(titleKey.contains("alice", ignoreCase = true))
    }

    @Test
    fun titleProfileCountsCodePointsAndNormalizationWithoutExposingText() {
        val profile = ChatSessionManagementPolicy.profileSessionTitle("  Ａlice\u200B 😊  ")
        assertEquals(13, profile.rawUtf16Length)
        assertEquals("alice 😊", ChatSessionManagementPolicy.normalizeSessionTitle("  Ａlice\u200B 😊  "))
        assertEquals(1, profile.formatCodePointCount)
        assertEquals(2, profile.leadingWhitespaceCodePointCount)
        assertEquals(2, profile.trailingWhitespaceCodePointCount)
        assertEquals(1, profile.symbolCodePointCount)
        assertTrue(profile.normalizedChanged)
        assertTrue(profile.unicodeScriptCounts.containsKey("LATIN"))
    }

    @Test
    fun matchesExactMomoConversationTitleTemplateWithoutFuzzyMatching() {
        assertEquals(
            ChatHeaderMatchMode.EXACT_NAME,
            ChatSessionManagementPolicy.matchChatHeader("Alice", "alice")
        )
        assertEquals(
            ChatHeaderMatchMode.WRAPPED_CONVERSATION_TITLE,
            ChatSessionManagementPolicy.matchChatHeader("权", "与权对话")
        )
        assertEquals(
            ChatHeaderMatchMode.WRAPPED_CONVERSATION_TITLE,
            ChatSessionManagementPolicy.matchChatHeader("半颗糖💗", "与半颗糖💗对话")
        )

        assertTrue(ChatSessionManagementPolicy.matchChatHeader("权", "与权聊天") == null)
        assertTrue(ChatSessionManagementPolicy.matchChatHeader("权", "与权对话2") == null)
        assertTrue(ChatSessionManagementPolicy.matchChatHeader("权", "与权儿对话") == null)
        assertTrue(ChatSessionManagementPolicy.matchChatHeader("", "与权对话") == null)
        assertTrue(ChatSessionManagementPolicy.matchChatHeader("权", "") == null)
    }

    @Test
    fun titleComparisonReportsShapeOfSuffixMismatchWithoutReturningText() {
        val comparison = ChatSessionManagementPolicy.compareSessionTitles("Alice", "Alice123")
        assertFalse(comparison.normalizedEqual)
        assertEquals(5, comparison.commonPrefixCodePointCount)
        assertEquals(0, comparison.commonSuffixCodePointCount)
        assertEquals(0, comparison.expectedUnmatchedCodePointCount)
        assertEquals(3, comparison.actualUnmatchedCodePointCount)
    }

    @Test
    fun sameNormalizedDisplayNameRowsAreBlockedAsAmbiguousIdentity() {
        val firstAlice = candidate(0, "Ａlice")
        val secondAlice = candidate(1, "alice")
        val bob = candidate(2, "Bob")

        val ambiguousKeys = ChatSessionManagementPolicy.ambiguousSessionIdentityKeys(
            listOf(firstAlice, secondAlice, bob)
        )
        assertEquals(setOf(ChatSessionManagementPolicy.stableSessionKey(firstAlice)), ambiguousKeys)
        assertEquals(
            bob,
            ChatSessionManagementPolicy.selectNext(
                listOf(firstAlice, secondAlice, bob), emptySet()
            )
        )
        assertNull(
            ChatSessionManagementPolicy.selectNext(
                listOf(firstAlice, secondAlice), emptySet()
            )
        )
    }

    @Test
    fun allThreeSameNameContactsAreBlockedRatherThanSelectingTheFirst() {
        val first = candidate(0, "乐乐")
        val second = candidate(1, "乐乐")
        val third = candidate(2, "乐乐")
        val candidates = listOf(first, second, third)

        val blockedKeys = ChatSessionManagementPolicy.ambiguousSessionIdentityKeys(candidates)

        assertEquals(setOf(ChatSessionManagementPolicy.stableSessionKey(first)), blockedKeys)
        assertNull(
            ChatSessionManagementPolicy.selectNext(
                candidates, attemptedKeys = emptySet(), blockedIdentityKeys = blockedKeys
            )
        )
    }

    @Test
    fun blockedIdentityRemainsExcludedEvenWhenOnlyOneMatchingRowIsVisibleLater() {
        val firstAlice = candidate(0, "Alice")
        val laterAlice = candidate(4, "ＡＬＩＣＥ")
        assertNull(
            ChatSessionManagementPolicy.selectNext(
                listOf(laterAlice),
                attemptedKeys = emptySet(),
                blockedIdentityKeys = setOf(ChatSessionManagementPolicy.stableSessionKey(firstAlice))
            )
        )
    }

    @Test
    fun previewChangesDoNotCauseSameContactToBeSelectedAgain() {
        val first = candidate(0, "Alice", preview = "new message")
        val updated = candidate(0, "Alice", preview = "another preview")
        assertEquals(
            ChatSessionManagementPolicy.stableSessionKey(first),
            ChatSessionManagementPolicy.stableSessionKey(updated)
        )
        assertNull(ChatSessionManagementPolicy.selectNext(
            listOf(updated), setOf(ChatSessionManagementPolicy.stableSessionKey(first))
        )) // The candidate is already in the attempted set.
    }
}

class R08PrivateViewportPolicyTest {
    @Test
    fun collectionPositionDecoderPreservesWindowAndRejectsInvalidRanges() {
        val window = "test:window|generation=4"
        assertEquals("collection-position:$window" to (3..7),
            ChatSessionManagementPolicy.collectionPositionFromKey("collection-position:$window:3:7"))
        for (key in listOf(null, "", "identity@0,0,10,10",
            "collection-position:$window:-1:7",
            "collection-position:$window:7:3",
            "collection-position:$window:x:7")) {
            assertNull(ChatSessionManagementPolicy.collectionPositionFromKey(key))
        }
    }

    @Test
    fun identityProjectionRetainsOrderAndDuplicatesWithoutPositionOrGeometry() {
        val keys = listOf("collection-position:window:1:2", "b@0,1,2,3",
            "a@0,4,2,6", "b@0,7,2,9", "@0,0,0,0")
        assertEquals(listOf("b", "a", "b"), ChatSessionManagementPolicy.orderedIdentityKeys(keys))
    }
}

class ContactIdentityManagerTest {
    @Test
    fun uniqueDisplayNameRemainsSnapshotScopedAndIsNeverPersistedAsContactIdentity() {
        val repository = FakeRepository()
        var id = 0
        val manager = ContactIdentityManager(repository) { "${++id}" }
        val first = manager.resolveSnapshot(
            "snapshot-1", listOf(ContactIdentityObservation("张三", true)), 100L
        ).single()
        val second = manager.resolveSnapshot(
            "snapshot-2", listOf(ContactIdentityObservation(" 张三 ", true)), 200L
        ).single()

        assertNotEquals(first.temporaryUserId, second.temporaryUserId)
        assertNull(first.contactId)
        assertNull(second.contactId)
        assertEquals(ContactIdentityConfidence.DISPLAY_NAME_PROVISIONAL, first.confidence)
        assertEquals(ContactIdentityConfidence.DISPLAY_NAME_PROVISIONAL, second.confidence)
        assertEquals(0, repository.contacts.size)
    }





    @Test
    fun duplicateNamesInSameSnapshotAreNotMergedAndSystemEntriesHaveNoContact() {
        val repository = FakeRepository()
        val manager = ContactIdentityManager(repository) { "id" }
        val resolved = manager.resolveSnapshot(
            "snapshot-1",
            listOf(
                ContactIdentityObservation("张三", true),
                ContactIdentityObservation("张三", true),
                ContactIdentityObservation("收到的招呼", false)
            ),
            100L
        )

        assertEquals(3, resolved.map { it.temporaryUserId }.distinct().size)
        assertEquals(ContactIdentityConfidence.AMBIGUOUS_DUPLICATE_NAME, resolved[0].confidence)
        assertEquals(ContactIdentityConfidence.AMBIGUOUS_DUPLICATE_NAME, resolved[1].confidence)
        assertEquals(ContactIdentityConfidence.NOT_A_PRIVATE_CHAT, resolved[2].confidence)
        assertNull(resolved[0].contactId)
        assertNull(resolved[1].contactId)
        assertNull(resolved[2].contactId)
        assertEquals(0, repository.contacts.size)
    }

}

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

class R02IdentityTraceTest {
    @Test
    fun provisionalAndDuplicateNamesStayTransientUntilPlatformEvidence() {
        val repository = FakeRepository()
        var id = 0
        val manager = ContactIdentityManager(repository) { "${++id}" }
        val trace = mutableListOf<String>()
        val provisional = manager.resolveSnapshot("s1", listOf(ContactIdentityObservation("fixture", true)), 100L).single()
        trace += "${provisional.confidence}:${provisional.contactId == null}:${repository.contacts.size}"
        val duplicate = manager.resolveSnapshot("s2", List(2) { ContactIdentityObservation("fixture", true) }, 200L)
        trace += "${duplicate.map { it.confidence }.distinct().single()}:${duplicate.all { it.contactId == null }}:${repository.contacts.size}"
        val verified = manager.resolveSnapshot("s3", listOf(
            ContactIdentityObservation("fixture", true, platformUserId = "fixture-1"),
            ContactIdentityObservation("fixture", true, platformUserId = "fixture-2")), 300L)
        trace += "${verified.map { it.confidence }.distinct().single()}:${verified[0].contactId != verified[1].contactId}:${repository.contacts.size}"
        val reordered = manager.resolveSnapshot("s4", listOf(
            ContactIdentityObservation("fixture", true, platformUserId = "fixture-2"),
            ContactIdentityObservation("fixture", true, platformUserId = "fixture-1")), 400L)
        trace += "reordered:${verified[0].contactId == reordered[1].contactId}:${verified[1].contactId == reordered[0].contactId}"
        assertEquals(listOf("DISPLAY_NAME_PROVISIONAL:true:0", "AMBIGUOUS_DUPLICATE_NAME:true:0",
            "PLATFORM_ID_VERIFIED:true:2", "reordered:true:true"), trace)
    }

}

class ContactHistoryResolverTest {
    private class Repository : ConversationRepository {
        val profiles = mutableListOf<ContactProfile>()
        val messages = mutableListOf<StoredConversationMessage>()
        override fun findContactsByIdentityKeyHash(identityKeyHash: String) = profiles.filter { it.identityKeyHash == identityKeyHash }
        override fun upsertContact(profile: ContactProfile) { profiles.add(profile) }
        override fun contactsSnapshot() = profiles.toList()
        override fun messagesForContact(contactId: String) = messages.filter { it.contactId == contactId }
        override fun persistMessages(contactId: String, conversationId: String, identityConfidence: String,
            capturedAtMillis: Long, messages: List<ConversationMessageInput>) = MessageStoreResult()
    }
    private fun profile(id: String, name: String = "小明", verified: Boolean = true) = ContactProfile(
        id, "hash-$id", name, "PLATFORM_USER_ID", if (verified) ContactIdentityConfidence.PLATFORM_ID_VERIFIED
        else ContactIdentityConfidence.DISPLAY_NAME_PROVISIONAL, 1, 2)
    private fun identity(id: String) = ContactRowIdentity("s", "t", id, ContactIdentityConfidence.PLATFORM_ID_VERIFIED)

    @Test fun previouslyCapturedIdLoadsHistoryWithoutAccountGateOrTitleMatch() {
        val repository = Repository()
        repository.messages.add(StoredConversationMessage("record", "c1", "momo-direct-c1", "m1", "INCOMING", "TEXT", "旧消息",
            "VERIFIED", "BUBBLE_GEOMETRY", ScreenRect(0, 1, 10, 2), "PLATFORM_ID_VERIFIED", 1, 1, 1))
        val history = ContactHistoryResolver(repository).loadDraftHistory(identity("c1"), "changed title")!!
        assertEquals("c1", history.contactId)
        assertEquals("旧消息", history.messages.single().content)
        assertEquals("LOCAL_PLATFORM_CONTACT", history.lookupSource)
        assertEquals("", history.accountKey)
    }

    @Test fun nicknameFindsPreviouslyCollectedPlatformContact() {
        val repository = Repository(); repository.profiles.add(profile("c1"))
        val resolver = ContactHistoryResolver(repository)
        assertEquals("c1", resolver.resolve(null, "与小明对话")?.contactId)
        assertEquals("c1", resolver.resolve(null, "小明")?.contactId)
    }

    @Test fun knownIdTakesPriorityOverNickname() {
        val repository = Repository(); repository.profiles.add(profile("other"))
        assertEquals("c1", ContactHistoryResolver(repository).resolve(identity("c1"), "小明")?.contactId)
    }

    @Test fun ambiguousNamesAndUncollectedIdentitiesAreNotGuessed() {
        val repository = Repository(); repository.profiles.add(profile("c1")); repository.profiles.add(profile("c2"))
        val resolver = ContactHistoryResolver(repository)
        assertNull(resolver.resolve(null, "小明"))
        assertNull(resolver.resolve(null, "小"))
        repository.profiles.clear(); repository.profiles.add(profile("provisional", verified = false))
        assertNull(resolver.resolve(null, "小明"))
    }
}

class R08DraftHistoryPreloadTest {
    private val identity = ContactRowIdentity("s", "t", "c1", ContactIdentityConfidence.PLATFORM_ID_VERIFIED)
    private fun history() = VerifiedDraftHistory("", "c1", "momo-direct-c1", emptyList(), "LOCAL_PLATFORM_CONTACT")
    private val context = ContactHistoryResolver.DraftHistoryPreload.Context(
        "visit-1", 7L, "AI_REPLY_PRIVATE_MESSAGES", "com.immomo.momo|windowId=11|generation=2|conversation=title"
    )

    @Test
    fun preloadIsConsumedOnceWithoutReadingRepositoryAgain() {
        val prepared = history()
        val fallback = history()
        var reads = 0
        val log = mutableListOf<String>()
        val preload = ContactHistoryResolver.DraftHistoryPreload(
            { id, title ->
                assertEquals(identity, id)
                assertEquals("title", title)
                if (++reads == 1) prepared else fallback
            }, { log.add(it) }
        )
        preload.clear()
        preload.prepare(identity, "title", context)
        assertSame(prepared, preload.consume(identity, "title", context))
        assertEquals(1, reads)
        assertSame(fallback, preload.consume(identity, "title", context))
        assertEquals(2, reads)
        assertTrue(log.any { it.contains("不重复查询") })
    }

    @Test
    fun clearAndUnverifiedIdentityDoNotCarryPrivateHistoryIntoAnotherVisit() {
        val prepared = history()
        val fallback = history()
        var reads = 0
        val preload = ContactHistoryResolver.DraftHistoryPreload(
            { _, _ -> if (++reads == 1) prepared else fallback }, {}
        )
        preload.prepare(identity, null, context)
        assertNull(preload.consume(null, null, context))
        assertEquals(1, reads)
        assertSame(fallback, preload.consume(identity, null, context))
        preload.prepare(identity, null, context)
        preload.clear()
        assertSame(fallback, preload.consume(identity, null, context))
        assertEquals(4, reads)
    }

    @Test
    fun separateRuntimeSlotsAndFailedReadFallbackAreIndependent() {
        val prepared = history()
        val one = ContactHistoryResolver.DraftHistoryPreload({ _, _ -> prepared }, {})
        val log = mutableListOf<String>()
        val two = ContactHistoryResolver.DraftHistoryPreload(
            { _, _ -> throw IllegalStateException("private error detail") }, { log.add(it) }
        )
        one.prepare(identity, null, context)
        assertNull(two.consume(identity, null, context))
        assertSame(prepared, one.consume(identity, null, context))
        assertTrue(log.single().contains("CONTACT_HISTORY_READ_FAILED"))
        assertTrue(log.none { it.contains("private error detail") })
    }

    @Test(expected = IllegalStateException::class)
    fun preloadFailureRetainsExistingPropagationSemantics() {
        val preload = ContactHistoryResolver.DraftHistoryPreload(
            { _, _ -> throw IllegalStateException("read failed") }, {}
        )
        preload.clear()
        preload.prepare(identity, null, context)
    }
}

/** An abandoned OCR preload must never become another verified contact's AI history. */
class R09dDraftHistoryIsolationTest {
    private fun identity(id: String) =
        ContactRowIdentity("snapshot", "temporary", id, ContactIdentityConfidence.PLATFORM_ID_VERIFIED)
    private fun history(id: String) =
        VerifiedDraftHistory("", id, "momo-direct-$id", emptyList(), "LOCAL_PLATFORM_CONTACT")
    private fun context(
        visitToken: String = "visit-1",
        runGeneration: Long = 7L,
        taskId: String = "AI_REPLY_PRIVATE_MESSAGES",
        windowSessionKey: String? = "com.immomo.momo|windowId=11|generation=2|conversation=title"
    ) = ContactHistoryResolver.DraftHistoryPreload.Context(visitToken, runGeneration, taskId, windowSessionKey)


    @Test
    fun matchingVerifiedContactRetainsSingleUsePreloadSemantics() {
        val a = identity("contact-a")
        val prepared = history("contact-a")
        val fallback = history("contact-a")
        var reads = 0
        val preload = ContactHistoryResolver.DraftHistoryPreload(
            { _, _ -> if (++reads == 1) prepared else fallback }, {}
        )
        val current = context()
        preload.prepare(a, "title", current)
        assertSame(prepared, preload.consume(a, "title", current))
        assertEquals(1, reads)
        assertSame(fallback, preload.consume(a, "title", current))
        assertEquals(2, reads)
    }

    @Test
    fun sameContactFromAnotherVisitRunTaskOrWindowCannotConsumeAnAbandonedPreload() {
        val contactA = identity("contact-a")
        val current = context()
        val changedContexts = listOf(
            current.copy(visitToken = "visit-2"),
            current.copy(runGeneration = 8L),
            current.copy(taskId = "AI_REPLY_RECEIVED_GREETINGS"),
            current.copy(windowSessionKey = "com.immomo.momo|windowId=12|generation=2|conversation=title")
        )
        changedContexts.forEach { changed ->
            val prepared = history("contact-a")
            val freshlyLoaded = history("contact-a")
            var reads = 0
            val preload = ContactHistoryResolver.DraftHistoryPreload(
                { requested, _ ->
                    assertEquals(contactA, requested)
                    if (++reads == 1) prepared else freshlyLoaded
                }, {}
            )

            preload.prepare(contactA, "title", current)
            assertSame(freshlyLoaded, preload.consume(contactA, "title", changed))
            assertEquals(2, reads)
        }
    }

    @Test
    fun incompleteWindowContextCannotCreateReusableHistory() {
        val verifiedContact = identity("contact-a")
        val current = context()
        val incomplete = current.copy(windowSessionKey = null)
        val freshlyLoaded = history("contact-a")
        var reads = 0
        val preload = ContactHistoryResolver.DraftHistoryPreload(
            { _, _ -> reads++; freshlyLoaded }, {}
        )

        preload.prepare(verifiedContact, "title", incomplete)
        assertEquals(0, reads)
        assertSame(freshlyLoaded, preload.consume(verifiedContact, "title", current))
        assertEquals(1, reads)
    }
}

class AiReplyPageStabilityTest {
    @Test
    fun transientUnknownKeepsConfirmedInboxOnlyWithSameFreshAnchorAndViewport() {
        val previous = snapshot(ChatPageKind.CHAT_LIST, generation = 8L, viewportTop = 160)
        val incoming = snapshot(ChatPageKind.UNKNOWN, generation = 8L, viewportTop = 172)

        val actual = stabilizeConfirmedChatList(previous, incoming)

        assertEquals(ChatPageKind.CHAT_LIST, actual.pageKind)
        assertEquals(incoming.chatListViewport, actual.chatListViewport)
        assertNotSame(incoming, actual)
    }

    @Test
    fun newWindowGenerationDoesNotReuseConfirmedInboxClassification() {
        val previous = snapshot(ChatPageKind.CHAT_LIST, generation = 8L)
        val incoming = snapshot(ChatPageKind.UNKNOWN, generation = 9L)

        assertSame(incoming, stabilizeConfirmedChatList(previous, incoming))
    }

    @Test
    fun missingCurrentNavigationAnchorEvidenceDoesNotPreserveClassification() {
        val previous = snapshot(ChatPageKind.CHAT_LIST, generation = 8L)
        val incoming = snapshot(ChatPageKind.UNKNOWN, generation = 8L).copy(
            structureEvidence = emptyList()
        )

        assertSame(incoming, stabilizeConfirmedChatList(previous, incoming))
    }

    @Test
    fun hiddenInboxRecyclerDoesNotPreserveConfirmedClassification() {
        val previous = snapshot(ChatPageKind.CHAT_LIST, generation = 8L)
        val incoming = snapshot(ChatPageKind.UNKNOWN, generation = 8L).copy(
            structureEvidence = snapshot(ChatPageKind.UNKNOWN, generation = 8L)
                .structureEvidence.map { node ->
                    if (node.viewId.endsWith("recyclerview")) node.copy(isVisibleToUser = false) else node
                }
        )

        assertSame(incoming, stabilizeConfirmedChatList(previous, incoming))
    }

    @Test
    fun deselectedMessageBubbleDoesNotPreserveConfirmedInboxClassification() {
        val previous = snapshot(ChatPageKind.CHAT_LIST, generation = 8L)
        val incoming = snapshot(ChatPageKind.UNKNOWN, generation = 8L).copy(
            structureEvidence = snapshot(ChatPageKind.UNKNOWN, generation = 8L)
                .structureEvidence.map { node ->
                    if (node.viewId.endsWith("fl_bubble_container")) node.copy(isSelected = false) else node
                }
        )

        assertSame(incoming, stabilizeConfirmedChatList(previous, incoming))
    }

    @Test
    fun positiveNonChatClassificationIsNeverOverridden() {
        val previous = snapshot(ChatPageKind.CHAT_LIST, generation = 8L)
        val incoming = snapshot(ChatPageKind.NON_CHAT, generation = 8L)

        assertSame(incoming, stabilizeConfirmedChatList(previous, incoming))
    }

    private fun snapshot(
        kind: ChatPageKind,
        generation: Long,
        viewportTop: Int = 160
    ) = ChatPageSnapshot(
        packageName = "com.immomo.momo",
        activityClass = "com.immomo.momo.maintab.MaintabActivity",
        pageKind = kind,
        scannedNodeCount = 30,
        editableInputCount = 0,
        messageListCount = 0,
        sendActionCount = 0,
        messageRelatedViewIdCount = 1,
        hasChatTab = true,
        messageListTarget = null,
        inputFieldTarget = null,
        structureEvidence = listOf(
            ChatPageNodeEvidence(
                path = "0/2",
                className = "android.widget.FrameLayout",
                viewId = "com.immomo.momo:id/maintab_layout_chat",
                left = 288,
                top = 1486,
                right = 432,
                bottom = 1600,
                childCount = 1,
                isEditable = false,
                isScrollable = false,
                isClickable = true,
                hasText = false,
                insideListCandidate = false,
                isVisibleToUser = true,
                boundsValid = true,
                isSelected = true
            ),
            ChatPageNodeEvidence(
                path = "0/2/0/0",
                className = "android.widget.RelativeLayout",
                viewId = "com.immomo.momo:id/fl_bubble_container",
                left = 288,
                top = 1499,
                right = 432,
                bottom = 1600,
                childCount = 2,
                isEditable = false,
                isScrollable = false,
                isClickable = false,
                hasText = false,
                insideListCandidate = false,
                isVisibleToUser = true,
                boundsValid = true,
                isSelected = true
            ),
            ChatPageNodeEvidence(
                path = "0/1/0",
                className = "androidx.recyclerview.widget.RecyclerView",
                viewId = "com.immomo.momo:id/recyclerview",
                left = 0,
                top = viewportTop,
                right = 720,
                bottom = 1460,
                childCount = 5,
                isEditable = false,
                isScrollable = true,
                isClickable = false,
                hasText = false,
                insideListCandidate = true,
                isVisibleToUser = true,
                boundsValid = true
            )
        ),
        chatListViewport = ScreenRect(0, viewportTop, 720, 1460),
        screenBounds = ScreenRect(0, 0, 720, 1600),
        sessionListNavigationTarget = SessionListNavigationTarget(
            nodeTarget = NodeTarget(
                window = WindowRef("com.immomo.momo", "com.immomo.momo.maintab.MaintabActivity", generation, 41),
                path = NodePath(listOf(0, 2)),
                expectedViewId = "com.immomo.momo:id/maintab_layout_chat",
                expectedClassName = "android.widget.FrameLayout"
            ),
            bounds = ScreenRect(288, 1486, 432, 1600)
        ),
        windowGeneration = generation
    )
}

class ChatMessageParserTest {
    private val parser = ChatMessageParser()
    private val listBounds = ScreenRect(0, 100, 1_000, 1_800)

    @Test
    fun leftAlignedBubbleIsIncomingAndRightAlignedBubbleIsOutgoing() {
        val result = parser.parse(
            listOf(
                candidate(0, ScreenRect(40, 200, 360, 280), "你好"),
                candidate(1, ScreenRect(640, 320, 960, 400), "你好呀")
            )
        )

        assertEquals(ChatMessageDirection.INCOMING, result[0].direction)
        assertEquals(ChatMessageDirection.OUTGOING, result[1].direction)
        assertEquals(DirectionEvidence.BUBBLE_GEOMETRY, result[0].directionEvidence)
    }

    @Test
    fun centerAlignedOrFullWidthBubbleRemainsUnknown() {
        val centered = candidate(0, ScreenRect(350, 200, 650, 280), "不确定的布局")
        val fullWidth = candidate(1, ScreenRect(20, 320, 980, 400), "全宽消息")

        val result = parser.parse(listOf(centered, fullWidth))

        assertTrue(result.all { it.direction == ChatMessageDirection.UNKNOWN })
        assertTrue(result.all { it.directionEvidence == DirectionEvidence.AMBIGUOUS })
    }

    @Test
    fun explicitAdapterDirectionHintTakesPrecedenceOverGeometry() {
        val result = parser.parse(
            listOf(
                candidate(
                    rowIndex = 0,
                    bubble = ScreenRect(650, 200, 950, 280),
                    text = "布局线索优先",
                    explicit = ChatMessageDirection.INCOMING
                )
            )
        ).single()

        assertEquals(ChatMessageDirection.INCOMING, result.direction)
        assertEquals(DirectionEvidence.EXPLICIT_LAYOUT_HINT, result.directionEvidence)
    }



    @Test
    fun avatarOnSameSideCorroboratesBubbleGeometry() {
        val result = parser.parse(
            listOf(
                candidate(
                    rowIndex = 0,
                    bubble = ScreenRect(90, 200, 390, 280),
                    text = "收到的消息",
                    avatar = ScreenRect(20, 210, 70, 260)
                )
            )
        ).single()

        assertEquals(ChatMessageDirection.INCOMING, result.direction)
        assertEquals(DirectionEvidence.BUBBLE_AND_AVATAR_GEOMETRY, result.directionEvidence)
    }

    @Test
    fun avatarOnOppositeSideMakesBubbleDirectionAmbiguous() {
        val result = parser.parse(
            listOf(
                candidate(
                    rowIndex = 0,
                    bubble = ScreenRect(40, 200, 340, 280),
                    text = "结构冲突",
                    avatar = ScreenRect(930, 210, 980, 260)
                )
            )
        ).single()

        assertEquals(ChatMessageDirection.UNKNOWN, result.direction)
        assertEquals(DirectionEvidence.AMBIGUOUS, result.directionEvidence)
    }

    @Test
    fun leftAvatarDisambiguatesLongBubbleWhoseCenterFallsInCenterBand() {
        // Mirrors the observed Momo layout: the bubble starts beside the left avatar but is
        // wide enough that its geometric center is almost exactly the center of the screen.
        val result = parser.parse(
            listOf(
                ChatMessageCandidate(
                    rowIndex = 0,
                    rowBounds = ScreenRect(0, 740, 720, 850),
                    bubbleBounds = ScreenRect(112, 756, 600, 838),
                    listBounds = ScreenRect(0, 100, 720, 1_800),
                    text = "一条较长的对方消息",
                    avatarBounds = ScreenRect(24, 748, 98, 822)
                )
            )
        ).single()

        assertEquals(ChatMessageDirection.INCOMING, result.direction)
        assertEquals(DirectionEvidence.BUBBLE_AND_AVATAR_GEOMETRY, result.directionEvidence)
    }

    @Test
    fun metadataOnlyRowsAreIgnored() {
        val result = parser.parse(
            listOf(
                candidate(0, ScreenRect(20, 200, 120, 230), "10:28"),
                candidate(1, ScreenRect(20, 250, 180, 280), "昨天"),
                candidate(2, ScreenRect(40, 320, 300, 390), "正常消息")
            )
        )

        assertEquals(1, result.size)
        assertEquals("正常消息", result.single().content)
    }

    @Test
    fun unsupportedMediaTypeIsPreservedWithoutExtractingPayload() {
        val result = parser.parse(
            listOf(
                candidate(
                    rowIndex = 0,
                    bubble = ScreenRect(40, 200, 340, 360),
                    text = null,
                    type = ChatMessageType.IMAGE
                )
            )
        ).single()

        assertEquals(ChatMessageType.IMAGE, result.type)
        assertNull(result.content)
        assertEquals(ChatMessageDirection.INCOMING, result.direction)
    }

    @Test
    fun systemMessagesNeverReceiveIncomingOrOutgoingDirection() {
        val result = parser.parse(
            listOf(
                candidate(
                    rowIndex = 0,
                    bubble = ScreenRect(200, 200, 800, 250),
                    text = "你们已经成为好友"
                )
            )
        ).single()

        assertEquals(ChatMessageType.SYSTEM, result.type)
        assertEquals(ChatMessageDirection.UNKNOWN, result.direction)
    }



    @Test
    fun appendingIncomingDoesNotRenameExistingOutgoingOrOcrRevision() {
        val old = candidate(0, ScreenRect(660, 200, 960, 270), "旧回复")
        val before = parser.parse(listOf(old)).single()
        val after = parser.parse(listOf(
            old.copy(text = "修正回复"),
            candidate(1, ScreenRect(40, 300, 340, 370), "新消息")
        ))
        assertEquals(before.stableLogicalMessageId, after.first().stableLogicalMessageId)
        assertNotEquals(before.effectiveContentRevision, after.first().effectiveContentRevision)
        assertNotEquals(after.first().stableLogicalMessageId, after.last().stableLogicalMessageId)
        assertEquals(ChatMessageDirection.OUTGOING, after.first().direction)
    }

    @Test
    fun messageAndBatchStringRepresentationsRedactBodies() {
        val message = parser.parse(
            listOf(candidate(0, ScreenRect(40, 200, 340, 270), "PRIVATE_CHAT_BODY_SENTINEL"))
        ).single()

        assertFalse(message.toString().contains("PRIVATE_CHAT_BODY_SENTINEL"))
        assertTrue(message.toString().contains("REDACTED"))
        val batch = ChatMessageBatch(
            status = MessageReadStatus.SUCCESS,
            windowSessionKey = "test-window",
            messages = listOf(message),
            scannedRowCount = 1,
            candidateRowCount = 1,
            truncated = false,
            capturedAtMillis = 1L
        )
        assertFalse(batch.toString().contains("PRIVATE_CHAT_BODY_SENTINEL"))
    }


    @Test
    fun candidateStringRepresentationRedactsRawMessageBody() {
        val candidate = candidate(
            rowIndex = 0,
            bubble = ScreenRect(40, 200, 340, 270),
            text = "PRIVATE_CANDIDATE_BODY_SENTINEL"
        )

        assertFalse(candidate.toString().contains("PRIVATE_CANDIDATE_BODY_SENTINEL"))
        assertTrue(candidate.toString().contains("REDACTED"))
    }

    @Test
    fun latestIncomingTextMessageSkipsOutgoingAndAmbiguousMessages() {
        val messages = parser.parse(
            listOf(
                candidate(0, ScreenRect(40, 200, 340, 270), "第一条收到"),
                candidate(1, ScreenRect(350, 300, 650, 370), "方向不明"),
                candidate(2, ScreenRect(660, 400, 960, 470), "自己发出"),
                candidate(3, ScreenRect(40, 500, 340, 570), "最新收到")
            )
        )
        val batch = ChatMessageBatch(
            status = MessageReadStatus.SUCCESS,
            windowSessionKey = "test-window",
            messages = messages,
            scannedRowCount = 4,
            candidateRowCount = 4,
            truncated = false,
            capturedAtMillis = 1L
        )

        assertEquals("最新收到", batch.latestIncomingTextMessage?.content)
        assertEquals(ChatMessageDirection.UNKNOWN, messages[1].direction)
    }

    @Test
    fun exposesEligibleIncomingMessagesInBottomToTopProcessingOrder() {
        val messages = parser.parse(
            listOf(
                candidate(0, ScreenRect(40, 200, 340, 270), "较早收到"),
                candidate(1, ScreenRect(660, 300, 960, 370), "自己发送"),
                candidate(2, ScreenRect(40, 400, 340, 470), "较新收到")
            )
        )
        val batch = ChatMessageBatch(
            status = MessageReadStatus.SUCCESS,
            windowSessionKey = "test-window",
            messages = messages,
            scannedRowCount = 3,
            candidateRowCount = 3,
            truncated = false,
            capturedAtMillis = 1L
        )

        assertEquals(
            listOf("较新收到", "自己发送", "较早收到"),
            batch.messagesBottomToTop.map { it.content }
        )
        assertEquals(
            listOf("较新收到", "自己发送", "较早收到"),
            batch.aiInputMessagesBottomToTop.map { it.content }
        )
        assertEquals(
            listOf("较新收到", "较早收到"),
            batch.incomingMessagesBottomToTop.map { it.content }
        )
    }

    @Test
    fun outputIsLimitedToMostRecentVisibleRows() {
        val candidates = (0 until 14).map { index ->
            candidate(index, ScreenRect(40, 200 + index * 80, 340, 260 + index * 80), "消息$index")
        }

        val result = parser.parse(candidates, limit = 10)

        assertEquals(10, result.size)
        assertEquals("消息4", result.first().content)
        assertEquals("消息13", result.last().content)
    }

    private fun candidate(
        rowIndex: Int,
        bubble: ScreenRect,
        text: String?,
        type: ChatMessageType = ChatMessageType.UNKNOWN,
        explicit: ChatMessageDirection? = null,
        time: String? = null,
        avatar: ScreenRect? = null
    ) = ChatMessageCandidate(
        rowIndex = rowIndex,
        rowBounds = ScreenRect(0, bubble.top - 10, 1_000, bubble.bottom + 10),
        bubbleBounds = bubble,
        listBounds = listBounds,
        text = text,
        typeHint = type,
        explicitDirectionHint = explicit,
        timeHint = time,
        avatarBounds = avatar
    )
}

class MessageListCheckpointVerificationTest {
    private val original = PrivateMessagesTraversalCheckpoint(
        attemptedSessionKeys = setOf("attempted-hash"),
        lockedUnreadSessionKeys = setOf("locked-hash"),
        ambiguousSessionIdentityKeys = emptySet(),
        lastStableVisibleKeys = listOf("old-viewport"),
        phase = "SCANNING_BOTTOM_TO_TOP",
        atTop = false,
        initialInboxPositionCheckCompleted = true,
        initialUnreadGateSwipeCompleted = true,
        lockedUnreadSetFinalized = true,
        normalInboxHadUnread = false,
        normalInboxUnreadStateUnknown = false,
        savedAtEpochMs = 123L,
        runGeneration = 1L,
        nextCursorKey = "cursor-hash"
    )

    private fun page(
        kind: ChatPageKind = ChatPageKind.CHAT_LIST,
        pkg: String = "com.immomo.momo"
    ): ChatPageSnapshot = ChatPageSnapshot(
        packageName = pkg,
        activityClass = "MainActivity",
        pageKind = kind,
        scannedNodeCount = 15,
        editableInputCount = 0,
        messageListCount = 0,
        sendActionCount = 0,
        messageRelatedViewIdCount = 0,
        hasChatTab = true,
        messageListTarget = null,
        inputFieldTarget = null
    )

    private fun fixture(
        scheduleRepository: RecoveryScheduleRepository? = null,
        recoveryTransactionManager: UnifiedRecoveryTransactionManager? = null
    ): Pair<MessageListCheckpointVerification, FakeScheduler> {
        val scheduler = FakeScheduler()
        return MessageListCheckpointVerification(
            scheduler = scheduler,
            targetPackage = { "com.immomo.momo" },
            currentRunGeneration = { 9L },
            onReadOnlyObservation = { scheduler.observations++ },
            scheduleRepository = scheduleRepository,
            recoveryTransactionManager = recoveryTransactionManager
        ) to scheduler
    }

    private fun MessageListCheckpointVerification.sample(
        gen: Long,
        fingerprint: String = "fresh-structural-page",
        source: RecoveryCheckpointRestoreSource = RecoveryCheckpointRestoreSource.PROCESS_RESTART,
        routeVerified: Boolean = true,
        currentPage: ChatPageSnapshot = page()
    ): RecoveryCheckpointVerificationResult = observe(
        checkpoint = original,
        checkpointId = "AI_REPLY_PRIVATE_MESSAGES:PROCESS_RESTART_CHECKPOINT",
        recoveryReason = "PROCESS_RESTART_CHECKPOINT",
        restoreSource = source,
        snapshot = currentPage,
        pageFingerprint = fingerprint,
        routeVerified = routeVerified,
        observationGeneration = gen
    )


    @Test
    fun p2StablePageDoesNotCompleteWhileOriginalBusinessFaultIsBlocked() {
        val (verifier, scheduler) = fixture()
        fun sample(gen: Long, evidence: PrivateListRecoveryFaultEvidence) = verifier.observe(
            checkpoint = original,
            checkpointId = "P2_ORIGINAL_FAULT",
            recoveryReason = "PRIVATE_INCOMPLETE_UNREAD_ROW",
            restoreSource = RecoveryCheckpointRestoreSource.PAGE_OBSERVATION,
            snapshot = page(),
            pageFingerprint = "same-stable-structure",
            routeVerified = true,
            observationGeneration = gen,
            originalFaultEvidence = evidence
        )
        val blocked = PrivateListRecoveryFaultEvidence.ORIGINAL_INCOMPLETE_STILL_BLOCKED
        val cleared = PrivateListRecoveryFaultEvidence.CLEARED
        assertTrue(sample(1L, blocked) is RecoveryCheckpointVerificationResult.Recovering)
        assertTrue(sample(2L, blocked) is RecoveryCheckpointVerificationResult.Recovering)
        assertFalse(verifier.completeResume())
        assertEquals(listOf(500L), scheduler.pendingDelays())
        assertEquals(RecoveryCheckpointVerificationResult.Verifying(1), sample(3L, cleared))
        assertTrue(sample(4L, blocked) is RecoveryCheckpointVerificationResult.Recovering)
        assertFalse(verifier.completeResume())
        assertEquals(RecoveryCheckpointVerificationResult.Verifying(1), sample(5L, cleared))
        assertEquals(RecoveryCheckpointVerificationResult.StaleEvidence, sample(5L, cleared))
        assertTrue(sample(6L, cleared) is RecoveryCheckpointVerificationResult.ResumeReady)
        assertTrue(verifier.completeResume())
        assertTrue(scheduler.pendingDelays().isEmpty())
    }

    @Test
    fun p3BlockedSamplesAndChangedScopePreserveSameBackoffAcrossRebinds() {
        val (verifier, scheduler) = fixture()
        fun sample(gen: Long, fingerprint: String, evidence: PrivateListRecoveryFaultEvidence) =
            verifier.observe(
                checkpoint = original,
                checkpointId = "P3_SAME_CHECKPOINT",
                recoveryReason = "PRIVATE_INCOMPLETE_UNREAD_ROW",
                restoreSource = RecoveryCheckpointRestoreSource.PAGE_OBSERVATION,
                snapshot = page(),
                pageFingerprint = fingerprint,
                routeVerified = true,
                observationGeneration = gen,
                originalFaultEvidence = evidence
            )
        val blocked = PrivateListRecoveryFaultEvidence.ORIGINAL_INCOMPLETE_STILL_BLOCKED
        val cleared = PrivateListRecoveryFaultEvidence.CLEARED
        assertTrue(sample(1L, "A", blocked) is RecoveryCheckpointVerificationResult.Recovering)
        scheduler.runNext(500L)
        assertEquals(listOf(1_000L), scheduler.pendingDelays())
        assertTrue(sample(2L, "B", blocked) is RecoveryCheckpointVerificationResult.Recovering)
        assertEquals(listOf(1_000L), scheduler.pendingDelays())
        scheduler.runNext(1_000L)
        assertEquals(RecoveryCheckpointVerificationResult.Verifying(1), sample(3L, "B", cleared))
        assertEquals(listOf(2_000L), scheduler.pendingDelays())
        verifier.deferOwnership()
        assertEquals(RecoveryCheckpointVerificationResult.Verifying(1), sample(4L, "B", cleared))
        assertEquals(listOf(2_000L), scheduler.pendingDelays())
        assertFalse(verifier.completeResume())
        assertTrue(sample(5L, "B", cleared) is RecoveryCheckpointVerificationResult.ResumeReady)
        assertTrue(verifier.completeResume())
        assertTrue(scheduler.pendingDelays().isEmpty())
    }

    @Test
    fun p2ClearedAndLocalRemediationProofsCannotShareStableSamples() {
        val (verifier, _) = fixture()
        fun sample(gen: Long, evidence: PrivateListRecoveryFaultEvidence) = verifier.observe(
            checkpoint = original,
            checkpointId = "P2_SCOPE",
            recoveryReason = "PRIVATE_INCOMPLETE_UNREAD_ROW",
            restoreSource = RecoveryCheckpointRestoreSource.PAGE_OBSERVATION,
            snapshot = page(),
            pageFingerprint = "same-structure",
            routeVerified = true,
            observationGeneration = gen,
            originalFaultEvidence = evidence
        )
        val local = PrivateListRecoveryFaultEvidence.LOCAL_REMEDIATION
        val cleared = PrivateListRecoveryFaultEvidence.CLEARED
        assertEquals(RecoveryCheckpointVerificationResult.Verifying(1), sample(1L, local))
        assertEquals(RecoveryCheckpointVerificationResult.Verifying(1), sample(2L, cleared))
        assertFalse(verifier.completeResume())
        assertTrue(sample(3L, cleared) is RecoveryCheckpointVerificationResult.ResumeReady)
        assertTrue(verifier.completeResume())
    }

    @Test
    fun temporarilyUnavailableSnapshotRejectsPriorSampleAndRetainsCheckpoint() {
        val (verifier, _) = fixture()
        assertEquals(RecoveryCheckpointVerificationResult.Verifying(1), verifier.sample(1L))
        assertTrue(verifier.reject(2L) is RecoveryCheckpointVerificationResult.Recovering)
        assertEquals(RecoveryCheckpointVerificationResult.Verifying(1), verifier.sample(3L))
        assertEquals(
            RecoveryCheckpointVerificationResult.ResumeReady("SCANNING_BOTTOM_TO_TOP"),
            verifier.sample(4L)
        )
        assertEquals(setOf("attempted-hash"), original.attemptedSessionKeys)
    }


    @Test
    fun restoredMessageListScheduleKeepsBackoffButRequiresTwoFreshObservations() {
        var saved: RecoveryScheduleSnapshot? = RecoveryScheduleSnapshot(
            taskId = "AI_REPLY_PRIVATE_MESSAGES", routeId = "AI_REPLY_PRIVATE_MESSAGES",
            runGeneration = 2L, recoveryReason = "CHECKPOINT_LOADED",
            checkpointId = "AI_REPLY_PRIVATE_MESSAGES:PROCESS_RESTART_CHECKPOINT",
            observationCount = 5L, nextObservationAtEpochMs = Long.MAX_VALUE,
            backoffStage = 3, touchActive = false
        )
        val repository = object : RecoveryScheduleRepository {
            override fun load(): RecoveryScheduleSnapshot? = saved
            override fun save(snapshot: RecoveryScheduleSnapshot) { saved = snapshot }
            override fun clear() { saved = null }
        }
        val (verifier, scheduler) = fixture(repository)

        assertEquals(RecoveryCheckpointVerificationResult.Verifying(1), verifier.sample(1L))
        assertEquals(5L, saved?.observationCount)
        assertEquals(9L, saved?.runGeneration)
        assertEquals(listOf(5_000L), scheduler.pendingDelays())
        assertEquals(
            RecoveryCheckpointVerificationResult.ResumeReady("SCANNING_BOTTOM_TO_TOP"),
            verifier.sample(2L)
        )
        assertTrue(verifier.completeResume())
        assertTrue(scheduler.pendingDelays().isEmpty())
        assertEquals(null, repository.load())
    }


    @Test
    fun unknownCheckpointPlanRestoresAcrossReconnectAndProcessRestartButNotNewCheckpoint() {
        val task = "AI_REPLY_PRIVATE_MESSAGES"
        var stored: RecoveryScheduleSnapshot? = RecoveryScheduleSnapshot(
            taskId = task, routeId = task, runGeneration = 2L, recoveryReason = "PAGE_ROUTE_CHANGED",
            checkpointId = AiReplyObservationRuntime.durableRecoveryCheckpointId(
                task, original.savedAtEpochMs, "PAGE_ROUTE_CHANGED"
            ),
            observationCount = 11L, nextObservationAtEpochMs = Long.MAX_VALUE,
            backoffStage = 4, touchActive = false
        )
        val repository = object : RecoveryScheduleRepository {
            override fun load(): RecoveryScheduleSnapshot? = stored
            override fun save(snapshot: RecoveryScheduleSnapshot) { stored = snapshot }
            override fun clear() { stored = null }
        }
        for (source in listOf(
            RecoveryCheckpointRestoreSource.SERVICE_RECONNECT,
            RecoveryCheckpointRestoreSource.PROCESS_RESTART
        )) {
            val (verifier, scheduler) = fixture(repository)
            assertEquals(
                RecoveryCheckpointVerificationResult.Verifying(1),
                verifier.observe(
                    checkpoint = original,
                    checkpointId = AiReplyObservationRuntime.durableRecoveryCheckpointId(
                        task, original.savedAtEpochMs, source.name
                    ),
                    recoveryReason = source.name, restoreSource = source,
                    snapshot = page(), pageFingerprint = "fresh-page",
                    routeVerified = true, observationGeneration = 1L
                )
            )
            assertEquals(11L, stored?.observationCount)
            assertEquals(4, stored?.backoffStage)
            assertEquals(9L, stored?.runGeneration)
            // Rebinding preserves the stage but its remaining delay decreases with wall time.
            assertTrue(scheduler.pendingDelays().single() in 0L..10_000L)
            verifier.reset()
        }
        val changedCheckpoint = original.copy(savedAtEpochMs = original.savedAtEpochMs + 1L)
        val (verifier, scheduler) = fixture(repository)
        assertEquals(
            RecoveryCheckpointVerificationResult.Verifying(1),
            verifier.observe(
                checkpoint = changedCheckpoint,
                checkpointId = AiReplyObservationRuntime.durableRecoveryCheckpointId(
                    task, changedCheckpoint.savedAtEpochMs, "PROCESS_RESTART_CHECKPOINT"
                ),
                recoveryReason = "PROCESS_RESTART_CHECKPOINT",
                restoreSource = RecoveryCheckpointRestoreSource.PROCESS_RESTART,
                snapshot = page(), pageFingerprint = "fresh-page",
                routeVerified = true, observationGeneration = 1L
            )
        )
        assertEquals(0L, stored?.observationCount)
        assertEquals(0, stored?.backoffStage)
        assertEquals(listOf(500L), scheduler.pendingDelays())
    }

    @Test
    fun twoFreshStructuralSamplesAreRequiredAndTimerCompletesAfterResume() {
        val (verifier, scheduler) = fixture()
        assertEquals(RecoveryCheckpointVerificationResult.Verifying(1), verifier.sample(1L))
        assertEquals(listOf(500L), scheduler.pendingDelays())
        assertEquals(
            RecoveryCheckpointVerificationResult.ResumeReady("SCANNING_BOTTOM_TO_TOP"),
            verifier.sample(2L)
        )
        assertTrue(verifier.completeResume())
        assertFalse(verifier.hasActiveVerification())
        assertTrue(scheduler.pendingDelays().isEmpty())
        // The shared verification never mutates business traversal state.
        assertEquals(setOf("attempted-hash"), original.attemptedSessionKeys)
        assertEquals("cursor-hash", original.nextCursorKey)
    }

    @Test
    fun mismatchedAndMissingRouteResetsSamplesInsteadOfReplayingCheckpoint() {
        val (verifier, _) = fixture()
        assertEquals(RecoveryCheckpointVerificationResult.Verifying(1), verifier.sample(1L))
        assertTrue(verifier.reject(2L) is RecoveryCheckpointVerificationResult.Recovering)
        assertEquals(RecoveryCheckpointVerificationResult.Verifying(1), verifier.sample(3L))
        assertFalse(verifier.sample(3L) is RecoveryCheckpointVerificationResult.ResumeReady)
        assertEquals(
            RecoveryCheckpointVerificationResult.ResumeReady("SCANNING_BOTTOM_TO_TOP"),
            verifier.sample(4L)
        )
    }


    @Test
    fun sharedManagerRebindsChangedFingerprintWithoutSupersedingPrimaryRecovery() {
        val manager = UnifiedRecoveryTransactionManager({ 9L })
        val (verifier, _) = fixture(recoveryTransactionManager = manager)
        val task = PrivateMessagesTaskController.TASK_ID
        val checkpointId = "AI_REPLY_PRIVATE_MESSAGES:PROCESS_RESTART_CHECKPOINT"
        val primary = RecoveryEventDispatcher(
            UnifiedRecoveryTransactionStateMachine(), sharedManager = manager
        )
        primary.activate(RecoveryEventIdentity(task, task, 9L, checkpointId, 0L))
        primary.dispatch(RecoveryTransactionEvent.UnknownPage("PAGE_ROUTE_CHANGED"))

        assertEquals(RecoveryCheckpointVerificationResult.Verifying(1), verifier.sample(1L, "page-A"))
        assertEquals(RecoveryCheckpointVerificationResult.Verifying(1), verifier.sample(2L, "page-B"))
        assertEquals(RecoveryTransactionState.RECOVERING, manager.snapshot(task)?.state)
        assertEquals(
            RecoveryCheckpointVerificationResult.ResumeReady("SCANNING_BOTTOM_TO_TOP"),
            verifier.sample(3L, "page-B")
        )
        assertTrue(verifier.completeResume())
        assertEquals(RecoveryTransactionState.RECOVERING, manager.snapshot(task)?.state)
        assertEquals(null, manager.snapshot(task, "AI_REPLY_PRIVATE_MESSAGES_CHECKPOINT"))
    }

    @Test
    fun sharedManagerDeniedOwnershipAndResetRequireFreshTwoSampleProof() {
        val manager = UnifiedRecoveryTransactionManager({ 9L })
        val (verifier, _) = fixture(recoveryTransactionManager = manager)
        assertEquals(RecoveryCheckpointVerificationResult.Verifying(1), verifier.sample(1L))
        assertTrue(verifier.sample(2L) is RecoveryCheckpointVerificationResult.ResumeReady)
        verifier.deferOwnership()
        assertEquals(RecoveryCheckpointVerificationResult.Verifying(1), verifier.sample(3L))
        assertTrue(verifier.sample(4L) is RecoveryCheckpointVerificationResult.ResumeReady)
        verifier.reset()
        assertEquals(RecoveryCheckpointVerificationResult.Verifying(1), verifier.sample(5L))
        assertTrue(verifier.sample(6L) is RecoveryCheckpointVerificationResult.ResumeReady)
    }

    @Test
    fun aChangedFreshFingerprintStartsAnIndependentTwoSampleCheck() {
        val (verifier, _) = fixture()
        assertEquals(RecoveryCheckpointVerificationResult.Verifying(1), verifier.sample(1L, "page-A"))
        assertEquals(RecoveryCheckpointVerificationResult.Verifying(1), verifier.sample(2L, "page-B"))
        assertEquals(
            RecoveryCheckpointVerificationResult.ResumeReady("SCANNING_BOTTOM_TO_TOP"),
            verifier.sample(3L, "page-B")
        )
    }

    @Test
    fun unconfirmedRouteWrongPackageAndStaleGenerationsNeverAuthorizeResume() {
        val (verifier, _) = fixture()
        assertEquals(
            RecoveryCheckpointVerificationResult.NoActiveCheckpoint,
            verifier.sample(1L, routeVerified = false)
        )
        assertEquals(
            RecoveryCheckpointVerificationResult.NoActiveCheckpoint,
            verifier.sample(2L, currentPage = page(pkg = "other.package"))
        )
        assertEquals(RecoveryCheckpointVerificationResult.Verifying(1), verifier.sample(3L))
        assertEquals(RecoveryCheckpointVerificationResult.StaleEvidence, verifier.sample(3L))
        assertEquals(RecoveryCheckpointVerificationResult.StaleEvidence, verifier.reject(2L))
        assertEquals(
            RecoveryCheckpointVerificationResult.ResumeReady("SCANNING_BOTTOM_TO_TOP"),
            verifier.sample(4L)
        )
    }

    @Test
    fun deniedOwnershipRequiresTwoNewObservationsAndNoImmediateResume() {
        val (verifier, _) = fixture()
        assertEquals(RecoveryCheckpointVerificationResult.Verifying(1), verifier.sample(1L))
        assertTrue(verifier.sample(2L) is RecoveryCheckpointVerificationResult.ResumeReady)
        verifier.deferOwnership()
        assertFalse(verifier.hasActiveVerification())
        assertEquals(RecoveryCheckpointVerificationResult.Verifying(1), verifier.sample(3L))
        assertTrue(verifier.sample(4L) is RecoveryCheckpointVerificationResult.ResumeReady)
    }

    @Test
    fun resetCancelsOldReadOnlyCallbackAndRestoresOnlyFromFreshData() {
        val (verifier, scheduler) = fixture()
        verifier.sample(1L, source = RecoveryCheckpointRestoreSource.SERVICE_RECONNECT)
        assertEquals(listOf(500L), scheduler.pendingDelays())
        verifier.reset()
        assertTrue(scheduler.pendingDelays().isEmpty())
        scheduler.runCancelled(500L)
        assertEquals(0, scheduler.observations)
        assertEquals(RecoveryCheckpointVerificationResult.Verifying(1), verifier.sample(2L))
        assertEquals(listOf(500L), scheduler.pendingDelays())
    }

    @Test
    fun independentlyWiredCheckpointVerifiersDoNotSharePageProofOrTimers() {
        val (first, firstScheduler) = fixture()
        val (second, secondScheduler) = fixture()

        assertEquals(RecoveryCheckpointVerificationResult.Verifying(1), first.sample(1L))
        assertFalse(second.hasActiveVerification())
        assertEquals(listOf(500L), firstScheduler.pendingDelays())
        assertTrue(secondScheduler.pendingDelays().isEmpty())

        assertEquals(RecoveryCheckpointVerificationResult.Verifying(1), second.sample(1L))
        assertEquals(
            RecoveryCheckpointVerificationResult.ResumeReady("SCANNING_BOTTOM_TO_TOP"),
            first.sample(2L)
        )
        // The second verifier must still require its own second fresh observation.
        assertTrue(second.hasActiveVerification())
        assertEquals(
            RecoveryCheckpointVerificationResult.ResumeReady("SCANNING_BOTTOM_TO_TOP"),
            second.sample(2L)
        )
        assertTrue(first.completeResume())
        assertFalse(first.hasActiveVerification())
        assertTrue(second.completeResume())
    }

    @Test
    fun unknownPageCheckpointUsesTheSharedPageObservationRestoreSource() {
        val (verifier, _) = fixture()
        assertEquals(
            RecoveryCheckpointVerificationResult.Verifying(1),
            verifier.sample(1L, source = RecoveryCheckpointRestoreSource.PAGE_OBSERVATION)
        )
        assertEquals(
            RecoveryCheckpointVerificationResult.ResumeReady("SCANNING_BOTTOM_TO_TOP"),
            verifier.sample(2L, source = RecoveryCheckpointRestoreSource.PAGE_OBSERVATION)
        )
    }

    private class FakeScheduler : TaskScheduler {
        private data class Entry(val delay: Long, val callback: () -> Unit, var cancelled: Boolean = false)
        private val entries = mutableListOf<Entry>()
        var observations = 0

        override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask {
            val entry = Entry(delayMillis, task)
            entries += entry
            return ScheduledTask { entry.cancelled = true }
        }

        fun pendingDelays(): List<Long> = entries.filterNot { it.cancelled }.map { it.delay }

        fun runCancelled(delay: Long) {
            val entry = entries.first { it.cancelled && it.delay == delay }
            entry.callback()
        }

        fun runNext(delay: Long) {
            val entry = entries.first { !it.cancelled && it.delay == delay }
            entry.cancelled = true
            entry.callback()
        }
    }
}

class PrivateMessagesTaskControllerTest {
    @Test
    fun pairedQuotaCountsUniqueVerifiedReceiptsAndResetsOnlySliceOnHandoff() {
        val privateQuota = AiReplyTaskSliceQuota()
        val greetingQuota = AiReplyTaskSliceQuota()
        assertFalse(privateQuota.record(""))
        assertTrue(privateQuota.record("send-one"))
        assertFalse(privateQuota.record("send-one"))
        assertFalse(privateQuota.reached)
        assertTrue(privateQuota.record("send-two"))
        assertTrue(privateQuota.reached)
        assertEquals(0, greetingQuota.completed)
        privateQuota.finishSlice()
        assertEquals(0, privateQuota.completed)
        assertFalse(privateQuota.record("send-two"))
        assertTrue(greetingQuota.record("greeting-one"))
        assertTrue(greetingQuota.record("greeting-two"))
        assertTrue(greetingQuota.reached)
        greetingQuota.resetRun()
        assertFalse(greetingQuota.reached)
        assertTrue(greetingQuota.record("greeting-one"))
    }

    @Test
    fun privateMessageTaskRequiresAnExplicitLeaseAndCanReleaseIt() {
        val coordinator = TaskCoordinator(UiOperationOwnershipCoordinator())
        val controller = PrivateMessagesTaskController(
            ownership = AiReplyTaskOwnership(
                coordinator = coordinator,
                currentRunGeneration = { 4L },
                onLog = {}
            )
        )
        controller.beginRun(4L)
        assertFalse(controller.ownsTask())
        assertTrue(controller.claimOwnership("start private-message task"))
        assertEquals(PrivateMessagesTaskController.TASK_ID, coordinator.activeTaskId())
        assertTrue(controller.ownsTask())
        assertTrue(controller.releaseOwnership("finish private-message task"))
        assertFalse(controller.ownsTask())
    }

    @Test
    fun staleRunCannotReuseOrClaimPrivateMessageTaskLease() {
        var generation = 2L
        val ownership = AiReplyTaskOwnership(
            TaskCoordinator(UiOperationOwnershipCoordinator()),
            { generation }, {}
        )
        val controller = PrivateMessagesTaskController(ownership)
        controller.beginRun(2L)
        assertTrue(controller.claimOwnership("old private-message run"))
        assertTrue(controller.ownsTask())

        generation = 3L
        assertFalse(controller.ownsTask())
        assertFalse(controller.claimOwnership("stale run must not regain UI lease"))
        controller.beginRun(3L)
        assertTrue(controller.claimOwnership("new private-message run"))
        assertTrue(controller.ownsTask())
    }

    @Test
    fun privateMessagesTaskOwnsItsTaskLeaseAndCanTransferItToAnotherAiTask() {
        val coordinator = TaskCoordinator(UiOperationOwnershipCoordinator())
        val ownership = AiReplyTaskOwnership(coordinator, { 9L }, {})
        val privateTask = PrivateMessagesTaskController(ownership)
        val greetingsTask = ReceivedGreetingsTaskController(ownership)
        privateTask.beginRun(9L)

        assertTrue(privateTask.claimOwnership("private start"))
        assertTrue(privateTask.ownsTask())
        assertTrue(greetingsTask.claimOwnership("greetings handoff"))
        assertFalse(privateTask.ownsTask())
        assertTrue(greetingsTask.ownsTask())
    }
}

class PrivateMessagesTaskExecutorTest {
    @Test
    fun refusesToInspectOrDispatchWhenTaskLeaseIsAlreadyStale() {
        var inspections = 0
        var dispatches = 0
        val executor = executor(
            snapshotProvider = { inspections++; validSnapshot() },
            ownsTask = { false },
            onDispatch = { dispatches++ }
        )

        val result = executor.openSession(key(candidate()), candidate().rowTarget.window, emptySet()) { _, _, _, _ -> }

        assertTrue(result is PrivateMessagesTaskExecutor.Attempt.Rejected)
        assertEquals(
            PrivateMessagesTaskExecutor.RejectionReason.OWNERSHIP_LOST,
            (result as PrivateMessagesTaskExecutor.Attempt.Rejected).reason
        )
        assertEquals(0, inspections)
        assertEquals(0, dispatches)
    }


    @Test
    fun readRecoveryRequiresExplicitOriginalObligationAtPreparationAndDelayedDispatch() {
        val read = candidate(unreadStatus = ChatUnreadStatus.READ)
        var current = validSnapshot(read)
        var permit = false
        var listener: GestureExecutionListener? = null
        var dispatches = 0
        val executor = executor(snapshotProvider = { current }, onListener = { listener = it },
            onDispatch = { dispatches++ })
        fun attempt() = executor.openSession(key(read), read.rowTarget.window, emptySet(),
            isInterruptedReadRecovery = { _, row -> permit && key(row) == key(read) }) { _, _, _, _ -> }
        assertEquals(PrivateMessagesTaskExecutor.RejectionReason.UNREAD_ADMISSION_CHANGED,
            (attempt() as PrivateMessagesTaskExecutor.Attempt.Rejected).reason)
        assertEquals(0, dispatches)
        permit = true
        val submitted = attempt() as PrivateMessagesTaskExecutor.Attempt.Submitted
        assertEquals(
            PrivateMessagesTaskExecutor.SessionSelectionMode.INTERRUPTED_TASK_RECOVERY,
            submitted.selectionMode
        )
        val guard = requireNotNull(listener)
        assertTrue(guard.isDispatchTargetCurrent(submitted.requestId))
        permit = false
        assertFalse(guard.isDispatchTargetCurrent(submitted.requestId))
        permit = true
        current = validSnapshot(candidate(unreadStatus = ChatUnreadStatus.UNKNOWN))
        assertFalse(guard.isDispatchTargetCurrent(submitted.requestId))
        assertEquals(1, dispatches)
    }

    @Test
    fun submitsOnlyAfterFreshRowIdentityBoundsViewportAndOwnershipAreConfirmed() {
        var dispatched: GestureIntentRequest? = null
        val freshCandidate = candidate()
        val executor = executor(
            snapshotProvider = { validSnapshot(freshCandidate) },
            onDispatch = { request -> dispatched = request }
        )
        var callbackId: String? = null

        val result = executor.openSession(key(candidate()), candidate().rowTarget.window, emptySet()) { requestId, _, _, _ ->
            callbackId = requestId
        }

        assertTrue(result is PrivateMessagesTaskExecutor.Attempt.Submitted)
        val submitted = result as PrivateMessagesTaskExecutor.Attempt.Submitted
        assertEquals(freshCandidate, submitted.candidate)
        assertEquals(
            PrivateMessagesTaskExecutor.SessionSelectionMode.NORMAL_UNREAD,
            submitted.selectionMode
        )
        assertEquals(GestureSubmission.ACCEPTED, submitted.submission)
        assertEquals(submitted.requestId, dispatched?.id)
        assertEquals(submitted.requestId, callbackId)
        assertTrue(dispatched?.description?.contains("打开已复核的会话行") == true)
        assertEquals(
            GestureFeedbackIntent.NAVIGATION_ENTRY,
            dispatched?.feedbackIntent
        )
    }

    @Test
    fun rechecksOwnershipAfterBuildingGestureAndBeforeDispatch() {
        var ownershipChecks = 0
        var dispatches = 0
        val executor = executor(
            snapshotProvider = { validSnapshot() },
            ownsTask = { ++ownershipChecks == 1 },
            onDispatch = { dispatches++ }
        )

        val result = executor.openSession(key(candidate()), candidate().rowTarget.window, emptySet()) { _, _, _, _ -> }

        assertTrue(result is PrivateMessagesTaskExecutor.Attempt.Rejected)
        assertEquals(
            PrivateMessagesTaskExecutor.RejectionReason.OWNERSHIP_LOST,
            (result as PrivateMessagesTaskExecutor.Attempt.Rejected).reason
        )
        assertEquals(2, ownershipChecks)
        assertEquals(0, dispatches)
    }


    @Test
    fun repeatedExtractionOfSameRowRejectsClickWithoutConfirmingIdentityConflict() {
        val selected = candidate()
        var dispatches = 0
        val executor = executor(
            snapshotProvider = { validSnapshot().copy(chatListCandidates = listOf(selected, selected)) },
            onDispatch = { dispatches++ }
        )
        val result = executor.openSession(key(selected), selected.rowTarget.window, emptySet()) { _, _, _, _ -> }
        val rejected = result as PrivateMessagesTaskExecutor.Attempt.Rejected
        assertEquals(PrivateMessagesTaskExecutor.RejectionReason.AMBIGUOUS_SESSION_IDENTITY, rejected.reason)
        assertFalse(rejected.confirmedIdentityBlock)
        assertEquals(0, dispatches)
    }

    @Test
    fun rejectsFreshDuplicateEvenWhenOneRowHasIncompletePreviewOrVerifiedIdentity() {
        val selected = candidate()
        val moved = candidate(rowIndex = 2, top = 500)
        val incomplete = candidate(rowIndex = 3, top = 700, previewValid = false)
        val verified = candidate(rowIndex = 3, top = 700).apply {
            contactIdentity = ContactRowIdentity("snapshot", "temp", "verified", ContactIdentityConfidence.PLATFORM_ID_VERIFIED)
        }
        for (duplicate in listOf(incomplete, verified)) {
            var dispatches = 0
            val executor = executor(
                snapshotProvider = { validSnapshot().copy(chatListCandidates = listOf(moved, duplicate)) },
                onDispatch = { dispatches++ }
            )
            val result = executor.openSession(key(selected), selected.rowTarget.window, emptySet()) { _, _, _, _ -> }
            assertEquals(PrivateMessagesTaskExecutor.RejectionReason.AMBIGUOUS_SESSION_IDENTITY,
                (result as PrivateMessagesTaskExecutor.Attempt.Rejected).reason)
            assertTrue(result.confirmedIdentityBlock)
            assertEquals(0, dispatches)
        }
    }

    @Test
    fun rejectsMissingIdentityAndNeverFallsBackToSameTitleForVerifiedContact() {
        val selected = candidate().apply {
            contactIdentity = ContactRowIdentity("snapshot", "temp", "selected-id", ContactIdentityConfidence.PLATFORM_ID_VERIFIED)
        }
        val other = candidate().apply {
            contactIdentity = ContactRowIdentity("snapshot", "temp", "other-id", ContactIdentityConfidence.PLATFORM_ID_VERIFIED)
        }
        var dispatches = 0
        val executor = executor(snapshotProvider = { validSnapshot(other) }, onDispatch = { dispatches++ })
        val result = executor.openSession(key(selected), selected.rowTarget.window, emptySet()) { _, _, _, _ -> }
        assertEquals(PrivateMessagesTaskExecutor.RejectionReason.SESSION_ROW_NOT_FOUND,
            (result as PrivateMessagesTaskExecutor.Attempt.Rejected).reason)
        assertEquals(0, dispatches)
    }

    @Test
    fun rejectsChangedWindowGenerationAndTruncatedEvidenceBeforeResolvingRow() {
        val selected = candidate()
        for ((page, expected) in listOf(
            validSnapshot(candidate(windowGeneration = 2L)).copy(windowGeneration = 2L) to
                PrivateMessagesTaskExecutor.RejectionReason.WINDOW_CONTEXT_CHANGED,
            validSnapshot().copy(chatListExtractionTruncated = true) to
                PrivateMessagesTaskExecutor.RejectionReason.PAGE_CHANGED
        )) {
            var dispatches = 0
            val executor = executor(snapshotProvider = { page }, onDispatch = { dispatches++ })
            val result = executor.openSession(key(selected), selected.rowTarget.window, emptySet()) { _, _, _, _ -> }
            assertEquals(expected, (result as PrivateMessagesTaskExecutor.Attempt.Rejected).reason)
            assertEquals(0, dispatches)
        }
    }


    @Test
    fun rejectsStaleTraversalOrderWithoutSubmittingGesture() {
        val selected = candidate()
        var dispatches = 0
        val executor = executor(snapshotProvider = { validSnapshot() }, onDispatch = { dispatches++ })
        val result = executor.openSession(key(selected), selected.rowTarget.window, emptySet(),
            isCurrentTraversalSelection = { fresh, selectedKey ->
                assertEquals(selectedKey, key(fresh.chatListCandidates.single()))
                false
            }) { _, _, _, _ -> }
        assertEquals(PrivateMessagesTaskExecutor.RejectionReason.TRAVERSAL_ORDER_CHANGED,
            (result as PrivateMessagesTaskExecutor.Attempt.Rejected).reason)
        assertEquals(0, dispatches)
    }

    @Test
    fun rechecksVisualIdentityQuarantineImmediatelyBeforeDispatch() {
        val selected = candidate()
        var blockedChecks = 0
        var dispatches = 0
        val executor = executor(
            snapshotProvider = { validSnapshot() },
            blocked = { ++blockedChecks >= 2 },
            onDispatch = { dispatches++ }
        )
        val result = executor.openSession(key(selected), selected.rowTarget.window, emptySet()) { _, _, _, _ -> }
        assertEquals(PrivateMessagesTaskExecutor.RejectionReason.AMBIGUOUS_SESSION_IDENTITY,
            (result as PrivateMessagesTaskExecutor.Attempt.Rejected).reason)
        assertEquals(0, dispatches)
    }

    private fun key(candidate: ChatListCandidateSnapshot) = ChatSessionManagementPolicy.stableSessionKey(candidate)

    private fun executor(
        snapshotProvider: () -> ChatPageSnapshot?,
        ownsTask: () -> Boolean = { true },
        blocked: (String) -> Boolean = { false },
        onListener: (GestureExecutionListener) -> Unit = {},
        onDispatch: (GestureIntentRequest) -> Unit
    ) = PrivateMessagesTaskExecutor(
        sessionPort = object : ChatSessionManagementPort {
            override fun beginSessionManagement(): String? = null
            override fun finishSessionManagement(): String? = null
            override fun captureSessionListSample(snapshot: ChatPageSnapshot, onComplete: (String?) -> Unit) =
                onComplete(null)
            override fun isSessionIdentityBlocked(sessionKey: String): Boolean = blocked(sessionKey)
            override fun resolveSessionTapBounds(
                snapshot: ChatPageSnapshot,
                candidate: ChatListCandidateSnapshot
            ): ScreenRect = ScreenRect(100, candidate.rowBounds.top + 20, 300, candidate.rowBounds.top + 100)
            override fun persistChatSample(
                snapshot: ChatPageSnapshot,
                batch: com.freedom.features.aireply.domain.message.ChatMessageBatch,
                sessionName: String?
            ): Int = 0
            override fun navigateBackToSessionList(): GlobalActionEvidence =
                GlobalActionEvidence(ActionDispatchFact.NOT_DISPATCHED, "TEST_BACK_NOT_DISPATCHED")
        },
        gesturePolicy = object : GestureApi {
            override fun captureContext(
                expectedWindow: WindowRef?,
                expectedCoordinates: GestureCoordinateContext?
            ) = GestureExecutionContext(
                runGeneration = 3L,
                targetWindow = requireNotNull(expectedWindow),
                coordinateContext = expectedCoordinates ?: GestureCoordinateContext(
                    displayId = 0,
                    widthPixels = 720,
                    heightPixels = 1600,
                    density = 2f,
                    rotationDegrees = 0
                )
            )

            override fun execute(
                request: GestureIntentRequest,
                listener: GestureExecutionListener
            ): GestureSubmission {
                onListener(listener)
                onDispatch(request)
                listener.onResult(GestureExecutionResult(request.id, GestureExecutionStatus.COMPLETED))
                return GestureSubmission.ACCEPTED
            }

            override fun cancelActive(commandId: String, reason: String): Boolean = false
        },
        inspectFreshPageSnapshot = snapshotProvider,
        targetPackage = { "com.immomo.momo" },
        ownsTask = ownsTask,
        nowMillis = { 123L }
    )

    private fun validSnapshot(
        candidate: ChatListCandidateSnapshot = candidate()
    ) = ChatPageSnapshot(
        packageName = "com.immomo.momo",
        activityClass = "MaintabActivity",
        pageKind = ChatPageKind.CHAT_LIST,
        scannedNodeCount = 30,
        editableInputCount = 0,
        messageListCount = 1,
        sendActionCount = 0,
        messageRelatedViewIdCount = 0,
        hasChatTab = true,
        messageListTarget = null,
        inputFieldTarget = null,
        chatListViewport = ScreenRect(0, 100, 720, 1400),
        screenBounds = ScreenRect(0, 0, 720, 1600),
        chatListCandidates = listOf(candidate),
        windowGeneration = 1L
    )

    private fun candidate(
        unreadStatus: ChatUnreadStatus = ChatUnreadStatus.UNREAD,
        rowIndex: Int = 0,
        top: Int = 200,
        name: String = "Sample Contact",
        windowGeneration: Long = 1L,
        previewValid: Boolean = true
    ): ChatListCandidateSnapshot {
        val row = ScreenRect(0, top, 720, top + 150)
        return ChatListCandidateSnapshot(
            rowIndex = rowIndex,
            rowTarget = NodeTarget(
                window = WindowRef("com.immomo.momo", "MaintabActivity", windowGeneration, 1),
                path = NodePath(listOf(0, rowIndex)),
                expectedClassName = "android.widget.RelativeLayout"
            ),
            rowBounds = row,
            rowVisibleToUser = true,
            intersectsViewport = true,
            fullyInsideViewport = true,
            rowBoundsValid = true,
            avatarBounds = ScreenRect(10, top + 10, 90, top + 130),
            avatarPath = NodePath(listOf(0, rowIndex, 0)),
            nameText = name,
            nameSource = ChatNodeTextSource.NODE_TEXT,
            nameNodePath = NodePath(listOf(0, rowIndex, 1)),
            nameBounds = ScreenRect(120, top + 15, 360, top + 50),
            nameNodeVisibleToUser = true,
            nameBoundsIntersectViewport = true,
            nameBoundsFullyInsideViewport = true,
            nameBoundsValid = true,
            previewText = "Preview",
            previewSource = ChatNodeTextSource.NODE_TEXT,
            previewNodePath = NodePath(listOf(0, rowIndex, 2)),
            previewBounds = ScreenRect(120, top + 60, 620, top + 100),
            previewNodeVisibleToUser = true,
            previewBoundsIntersectViewport = true,
            previewBoundsFullyInsideViewport = true,
            previewBoundsValid = previewValid,
            timestampText = "10:20",
            timestampSource = ChatNodeTextSource.NODE_TEXT,
            timestampNodePath = null,
            timestampBounds = null,
            timestampNodeVisibleToUser = false,
            unreadStatus = unreadStatus
        )
    }
}

class PrivateMessagesTraversalTaskExecutorTest {

    private fun executorForPositionedLockedUnreadScan() = PrivateMessagesTraversalTaskExecutor().apply {
        initialInboxPositionCheckCompleted = true
        initialUnreadGateSwipeCompleted = true
        lockedUnreadSetFinalized = true
        phase = SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP
    }


    private fun executorForLockedUnreadScan() = PrivateMessagesTraversalTaskExecutor().apply {
        initialUnreadGateSwipeCompleted = true
        lockedUnreadSetFinalized = true
        phase = SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP
    }


    private fun executorAfterUnreadGate() = PrivateMessagesTraversalTaskExecutor().apply {
        initialUnreadGateSwipeCompleted = true
    }

    @Test
    fun completionReceiptIsVisitLocalAndClearsOnlyWhenConfirmationRetires() {
        val executor = PrivateMessagesTraversalTaskExecutor()
        executor.currentSessionKey = "session"
        executor.prepareConfirmedSendReturnCheckpoint(runGeneration = executor.checkpointRunGeneration, sendConfirmationId = "durable-prior-receipt", observedVisit = true, currentSessionKey = null)
        executor.currentSessionSendConfirmed = true
        executor.retainPrivateCompletionReceipt("confirmed-send")
        assertEquals("confirmed-send", executor.confirmedPrivateCompletionReceipt)
        executor.currentSessionSendConfirmed = true
        assertEquals("confirmed-send", executor.confirmedPrivateCompletionReceipt)
        executor.currentSessionSendConfirmed = false
        assertNull(executor.confirmedPrivateCompletionReceipt)
        assertEquals("session", executor.currentSessionKey)
        assertEquals("durable-prior-receipt", executor.checkpointLastSuccessfulTaskId)
    }

    @Test
    fun confirmedSendCheckpointTransitionPreservesObservedVisitCursor() {
        val executor = PrivateMessagesTraversalTaskExecutor()
        executor.restore(executor.checkpoint().copy(
            runGeneration = 4L,
            lastSuccessfulTaskId = "prior-receipt",
            nextCursorKey = "prior-cursor",
            traversalDirection = "TOP_TO_BOTTOM"
        ))

        executor.prepareConfirmedSendReturnCheckpoint(
            runGeneration = 5L,
            sendConfirmationId = null,
            observedVisit = true,
            currentSessionKey = "current-session"
        )

        assertEquals(5L, executor.checkpointRunGeneration)
        assertEquals("prior-receipt", executor.checkpointLastSuccessfulTaskId)
        assertEquals("prior-cursor", executor.checkpointNextCursorKey)
        assertEquals("TOP_TO_BOTTOM", executor.checkpointTraversalDirection)

        executor.prepareConfirmedSendReturnCheckpoint(
            runGeneration = 6L,
            sendConfirmationId = "confirmed-receipt",
            observedVisit = false,
            currentSessionKey = "current-session"
        )
        assertEquals(6L, executor.checkpointRunGeneration)
        assertEquals("confirmed-receipt", executor.checkpointLastSuccessfulTaskId)
        assertEquals("current-session", executor.checkpointNextCursorKey)
        assertEquals("BOTTOM_TO_TOP", executor.checkpointTraversalDirection)
    }

    @Test
    fun clearingChildBindingDoesNotRetireParentReceiptOrAlterCheckpointEvidence() {
        val executor = PrivateMessagesTraversalTaskExecutor()
        val row = candidate(1, "Alice", ChatUnreadStatus.UNREAD)
        val target = com.freedom.features.aireply.ports.ChatDraftInputTarget(
            "com.immomo.momo", "MaintabActivity", "window", "chat", "window",
            row.rowTarget, "Alice", null
        )
        val checkpoint = com.freedom.features.aireply.domain.contact.ContactFollowUpCheckpoint(
            "a".repeat(64),
            com.freedom.features.aireply.domain.contact.ContactFollowUpStep.IMAGE_OPEN_ALBUM
        )
        executor.currentSessionSendConfirmed = true
        executor.retainPrivateCompletionReceipt("confirmed-send")
        val old = executor.beginPrivateFollowUpBinding("contact", "confirmed-send", target, checkpoint)
        assertTrue(executor.activePrivateFollowUp === old)
        assertEquals(checkpoint, old.checkpoint)
        executor.clearPrivateFollowUpBinding()
        assertNull(executor.activePrivateFollowUp)
        assertTrue(executor.currentSessionSendConfirmed)
        assertEquals("confirmed-send", executor.confirmedPrivateCompletionReceipt)
        val replacement = executor.beginPrivateFollowUpBinding("contact", "confirmed-send", target, checkpoint)
        assertTrue(executor.activePrivateFollowUp === replacement)
        assertFalse(old === replacement)
        assertEquals(0L, replacement.observationCount)
        assertFalse(replacement.unconfirmedReported)
        assertEquals(checkpoint, old.checkpoint)
    }

    @Test
    fun provisionalVisitRollbackPreservesOtherAttemptsAndTraversalEvidence() {
        val executor = PrivateMessagesTraversalTaskExecutor()
        val selected = candidate(1, "Alice", ChatUnreadStatus.UNREAD)
        val other = candidate(0, "Bob", ChatUnreadStatus.UNREAD)
        val selectedKey = key(selected)
        val otherKey = key(other)
        executor.phase = SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP
        executor.lockedUnreadSessionKeys += selectedKey
        executor.lockedUnreadSessionKeys += otherKey
        executor.attemptedSessionKeys += selectedKey
        executor.attemptedSessionKeys += otherKey
        executor.sessionActionCount = 2
        executor.beginSession(selected, selectedKey, "source")
        executor.expectedPrivateSessionDetailNavigation =
            ExpectedPrivateSessionDetailNavigation(selectedKey, "Alice", "source", 1L)
        executor.currentSessionBinding = CurrentSessionBinding("source", null, null, null, "chat", "surface")
        executor.rollbackProvisionalVisit(selectedKey)
        assertEquals(setOf(otherKey), executor.attemptedSessionKeys)
        assertEquals(setOf(selectedKey, otherKey), executor.lockedUnreadSessionKeys)
        assertEquals(SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP, executor.phase)
        assertEquals(1, executor.sessionActionCount)
        assertEquals(selectedKey, executor.missedPrivateSessionTapKey)
        assertEquals(1, executor.missedPrivateSessionTapCount)
        assertNull(executor.currentSessionKey)
        assertNull(executor.currentSessionBinding)
        assertNull(executor.expectedPrivateSessionDetailNavigation)
        executor.rollbackProvisionalVisit(selectedKey)
        assertEquals(1, executor.sessionActionCount)
        assertEquals(2, executor.missedPrivateSessionTapCount)
    }

    @Test
    fun verifiedDetailRebindPreservesSourceAnchorAndNavigationIntent() {
        val executor = PrivateMessagesTraversalTaskExecutor()
        val navigation = ExpectedPrivateSessionDetailNavigation("key", "Alice", "source", 1L)
        val original = CurrentSessionBinding("source", "1.2", null, null, "old-chat", "old-surface")
        executor.expectedPrivateSessionDetailNavigation = navigation
        executor.currentSessionBinding = original
        executor.rebindVerifiedDetail(original, "new-chat", "new-surface")
        assertEquals(original.copy(chatWindowKey = "new-chat", chatSurfaceKey = "new-surface"),
            executor.currentSessionBinding)
        assertEquals("new-chat", executor.currentSessionWindowKey)
        assertEquals(navigation, executor.expectedPrivateSessionDetailNavigation)
    }

    @Test
    fun identityReturnMigratesFrozenUnreadAndPreservesViewport() {
        val executor = PrivateMessagesTraversalTaskExecutor()
        val original = candidate(1, "Alice", ChatUnreadStatus.UNREAD)
        val other = candidate(0, "Bob", ChatUnreadStatus.READ)
        val oldKey = key(original)
        executor.phase = SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP
        executor.lockedUnreadSetFinalized = true
        executor.lockedUnreadSessionKeys += oldKey
        executor.lastStableSessionListVisibleKeys = executor.visibleSessionKeys(snapshot(other, original))
        assertTrue(executor.beginIdentityReturn(original, 4))
        val verified = candidate(1, "Alice", ChatUnreadStatus.UNREAD).apply {
            contactIdentity = ContactRowIdentity("s", "u", "contact-1", ContactIdentityConfidence.PLATFORM_ID_VERIFIED)
        }
        val returned = snapshot(other, verified).copy(windowGeneration = 1)
        assertEquals(null, executor.selectNextCandidate(returned.chatListCandidates, executor.lockedUnreadSessionKeys))
        val result = executor.reconcileIdentityReturn(returned, 4)
        assertEquals(PrivateMessagesTraversalTaskExecutor.IdentityReturnStatus.RESTORED, result.status)
        assertEquals(setOf(key(verified)), executor.lockedUnreadSessionKeys)
        assertEquals(verified, executor.selectNextCandidate(returned.chatListCandidates, executor.lockedUnreadSessionKeys))
        val evaluation = executor.evaluateListSnapshot(returned, false, 2)
        assertFalse(evaluation.viewportPositionInvalidated)
        assertEquals(verified, evaluation.nextCandidate)
    }

    @Test
    fun identityReturnRejectsChangedPositionAmbiguityUnreadAndStaleGeneration() {
        for (scenario in 0..8) {
            val executor = PrivateMessagesTraversalTaskExecutor()
            val original = candidate(1, "Alice", ChatUnreadStatus.UNREAD)
            val other = candidate(0, "Bob", ChatUnreadStatus.READ)
            val oldKey = key(original)
            executor.lockedUnreadSessionKeys += oldKey
            executor.lastStableSessionListVisibleKeys = executor.visibleSessionKeys(snapshot(other, original))
            assertTrue(executor.beginIdentityReturn(original, 4))
            val unread = when (scenario) {
                2 -> ChatUnreadStatus.READ
                5 -> ChatUnreadStatus.UNKNOWN
                else -> ChatUnreadStatus.UNREAD
            }
            val verified = candidate(1, "Alice", unread).apply {
                contactIdentity = ContactRowIdentity("s", "u", "contact-1", ContactIdentityConfidence.PLATFORM_ID_VERIFIED)
            }
            val currentOther = if (scenario == 0) candidate(0, "Bob", ChatUnreadStatus.READ, top = 120) else other
            val returned = when (scenario) {
                1 -> snapshot(currentOther, verified, candidate(2, "Alice", ChatUnreadStatus.UNREAD))
                6 -> snapshot(currentOther)
                7 -> snapshot(currentOther, verified).copy(activityClass = "OtherActivity")
                8 -> snapshot(currentOther, verified).copy(chatListExtractionTruncated = true)
                else -> snapshot(currentOther, verified)
            }
            if (scenario == 4) executor.attemptedSessionKeys += oldKey
            val result = executor.reconcileIdentityReturn(returned.copy(windowGeneration = 1), if (scenario == 3) 5 else 4)
            assertEquals(PrivateMessagesTraversalTaskExecutor.IdentityReturnStatus.REJECTED, result.status)
            assertEquals(setOf(oldKey), executor.lockedUnreadSessionKeys)
        }
    }

    @Test
    fun identityReturnWaitsForVerifiedIdentityAndResetInvalidatesIt() {
        val executor = PrivateMessagesTraversalTaskExecutor()
        val original = candidate(0, "Alice", ChatUnreadStatus.UNREAD)
        executor.lockedUnreadSessionKeys += key(original)
        executor.lastStableSessionListVisibleKeys = executor.visibleSessionKeys(snapshot(original))
        assertTrue(executor.beginIdentityReturn(original, 4))
        assertEquals(PrivateMessagesTraversalTaskExecutor.IdentityReturnStatus.WAITING,
            executor.reconcileIdentityReturn(snapshot(original).copy(windowGeneration = 1), 4).status)
        executor.reset()
        assertFalse(executor.identityReturnPending)
        assertEquals(PrivateMessagesTraversalTaskExecutor.IdentityReturnStatus.REJECTED,
            executor.reconcileIdentityReturn(snapshot(original).copy(windowGeneration = 1), 4).status)
    }

    @Test
    fun unknownAdmissionAllowsIndependentRowsAndClearsOnlyOnExplicitIdentityEvidence() {
        val executor = executorAfterUnreadGate()
        val known = candidate(0, "Known", ChatUnreadStatus.UNREAD)
        val unresolved = candidate(1, "Unknown", ChatUnreadStatus.UNKNOWN)
        val blocked = executor.evaluateListSnapshot(snapshot(known, unresolved), false, 2)
        assertEquals(PrivateMessagesUnreadAdmissionDecision.CONTINUE_BOTTOM_POSITIONING, blocked.unreadAdmissionDecision)
        assertTrue(executor.normalInboxUnreadStateUnknown)
        assertEquals(setOf(key(unresolved)), executor.unresolvedUnknownUnreadKeys)

        val restored = PrivateMessagesTraversalTaskExecutor().apply { restore(executor.checkpoint()) }
        val resolved = candidate(1, "Unknown", ChatUnreadStatus.READ)
        val result = restored.evaluateListSnapshot(snapshot(known, resolved), false, 2)
        assertEquals(PrivateMessagesUnreadAdmissionDecision.CONTINUE_BOTTOM_POSITIONING, result.unreadAdmissionDecision)
        assertFalse(restored.normalInboxUnreadStateUnknown)
        assertTrue(restored.unresolvedUnknownUnreadKeys.isEmpty())
        assertEquals(setOf(key(known)), restored.lockedUnreadSessionKeys)
    }


    @Test
    fun legacyCheckpointNeedsOriginalStableViewportBeforeUnknownIsCleared() {
        val legacy = PrivateMessagesTraversalTaskExecutor().apply {
            initialUnreadGateSwipeCompleted = true
            phase = SessionListTraversalPhase.SEEKING_UNREAD_BOUNDARY
            normalInboxUnreadStateUnknown = true
            lastStableSessionListVisibleKeys = visibleSessionKeys(snapshot(
                candidate(0, "Known", ChatUnreadStatus.UNREAD),
                candidate(1, "Unknown", ChatUnreadStatus.UNKNOWN)
            ))
        }.checkpoint()
        val executor = PrivateMessagesTraversalTaskExecutor().apply { restore(legacy) }
        val changed = snapshot(candidate(4, "Different", ChatUnreadStatus.UNREAD))
        assertEquals(PrivateMessagesUnreadAdmissionDecision.UNKNOWN_BLOCKED,
            executor.evaluateUnreadAdmission(changed))
        val same = snapshot(
            candidate(0, "Known", ChatUnreadStatus.UNREAD),
            candidate(1, "Unknown", ChatUnreadStatus.READ)
        )
        assertEquals(PrivateMessagesUnreadAdmissionDecision.CONTINUE_BOTTOM_POSITIONING,
            executor.evaluateUnreadAdmission(same))
        assertFalse(executor.normalInboxUnreadStateUnknown)
    }

    @Test
    fun zeroEligibleUnknownIsNotEnoughWhenOriginalUnknownRowBecomesIncomplete() {
        val executor = executorAfterUnreadGate()
        val known = candidate(0, "Known", ChatUnreadStatus.UNREAD)
        val unknown = candidate(1, "Uncertain", ChatUnreadStatus.UNKNOWN)
        val first = snapshot(known, unknown)
        executor.recordViewportUnreadEvidence(first, receivedGreetingsActive = false)
        assertEquals(PrivateMessagesUnreadAdmissionDecision.CONTINUE_BOTTOM_POSITIONING,
            executor.evaluateListSnapshot(first, false, 2).unreadAdmissionDecision)

        // The row still has an unknown status, but is now ineligible due to missing geometry.
        // It is unsafe to declare the old evidence resolved just because eligibleUnknown=0.
        val incomplete = snapshot(known, candidate(1, "Uncertain", ChatUnreadStatus.UNKNOWN, previewBoundsValid = false))
        executor.recordViewportUnreadEvidence(incomplete, receivedGreetingsActive = false)
        assertEquals(PrivateMessagesUnreadAdmissionDecision.CONTINUE_BOTTOM_POSITIONING,
            executor.evaluateListSnapshot(incomplete, false, 2).unreadAdmissionDecision)
        assertTrue(executor.normalInboxUnreadStateUnknown)
        assertEquals(setOf(key(unknown)), executor.unresolvedUnknownUnreadKeys)
    }

    @Test
    fun legacyCheckpointDoesNotReleaseIfPrivateUnknownRowIsNowIneligible() {
        val known = candidate(0, "Known", ChatUnreadStatus.UNREAD)
        val unresolved = candidate(1, "Unknown", ChatUnreadStatus.UNKNOWN)
        val old = PrivateMessagesTraversalTaskExecutor().apply {
            initialUnreadGateSwipeCompleted = true
            phase = SessionListTraversalPhase.SEEKING_UNREAD_BOUNDARY
            normalInboxUnreadStateUnknown = true
            lastStableSessionListVisibleKeys = visibleSessionKeys(snapshot(known, unresolved))
        }.checkpoint()
        val executor = PrivateMessagesTraversalTaskExecutor().apply { restore(old) }
        val stillUnknown = snapshot(known, candidate(1, "Unknown", ChatUnreadStatus.UNKNOWN, previewBoundsValid = false))
        assertEquals(PrivateMessagesUnreadAdmissionDecision.UNKNOWN_BLOCKED,
            executor.evaluateUnreadAdmission(stillUnknown))
        assertTrue(executor.normalInboxUnreadStateUnknown)
    }

    @Test
    fun currentViewportAndTriStateUnreadAdmissionRemainDistinct() {
        val executor = PrivateMessagesTraversalTaskExecutor()
        val unread = candidate(0, "Unread", ChatUnreadStatus.UNREAD)
        val unknown = candidate(1, "Unknown", ChatUnreadStatus.UNKNOWN)

        assertEquals(
            PrivateMessagesUnreadAdmissionDecision.CONTINUE_BOTTOM_POSITIONING,
            executor.evaluateUnreadAdmission(snapshot(unread))
        )
        assertEquals(setOf(key(unread)), executor.lockedUnreadSessionKeys)
        assertFalse(executor.lockedUnreadSetFinalized)
        assertEquals(
            PrivateMessagesUnreadAdmissionDecision.CONTINUE_BOTTOM_POSITIONING,
            executor.evaluateUnreadAdmission(snapshot(unread, unknown))
        )
        assertEquals(setOf(key(unread)), executor.lockedUnreadSessionKeys)
        assertTrue(executor.normalInboxUnreadStateUnknown)

        executor.reset()
        executor.atTop = true
        val readTop = snapshot(candidate(2, "Read", ChatUnreadStatus.READ))
        assertEquals(PrivateMessagesUnreadAdmissionDecision.WAIT_FOR_UNREAD_BOUNDARY_CONFIRMATION,
            executor.evaluateUnreadAdmission(readTop))
        assertEquals(PrivateMessagesUnreadAdmissionDecision.NO_UNREAD,
            executor.evaluateUnreadAdmission(readTop))

        executor.reset()
        executor.initialUnreadGateSwipeCompleted = true
        assertEquals(
            PrivateMessagesUnreadAdmissionDecision.CONTINUE_BOTTOM_POSITIONING,
            executor.evaluateUnreadAdmission(snapshot(unread))
        )
        assertEquals(setOf(key(unread)), executor.lockedUnreadSessionKeys)
        assertEquals(SessionListTraversalPhase.SEEKING_UNREAD_BOUNDARY, executor.phase)

        val read = candidate(2, "Read", ChatUnreadStatus.READ, top = 700)
        assertEquals(
            PrivateMessagesUnreadAdmissionDecision.WAIT_FOR_UNREAD_BOUNDARY_CONFIRMATION,
            executor.evaluateUnreadAdmission(snapshot(read))
        )
        assertEquals(
            PrivateMessagesUnreadAdmissionDecision.UNREAD_BOUNDARY_CONFIRMED,
            executor.evaluateUnreadAdmission(snapshot(read))
        )
        assertEquals(SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP, executor.phase)
        assertTrue(executor.lockedUnreadSetFinalized)
    }

    @Test
    fun listSnapshotEvaluationOwnsUnreadAdmissionAndFrozenCandidateSelection() {
        val executor = PrivateMessagesTraversalTaskExecutor()
        val top = candidate(0, "Top", ChatUnreadStatus.UNREAD, top = 100)
        val bottom = candidate(1, "Bottom", ChatUnreadStatus.UNREAD, top = 400)

        val first = executor.evaluateListSnapshot(
            snapshot(bottom, top),
            wasWaitingForUnread = false,
            maxNoProgressScrolls = 2
        )
        assertEquals(PrivateMessagesUnreadAdmissionDecision.CONTINUE_BOTTOM_POSITIONING, first.unreadAdmissionDecision)
        assertEquals(null, first.nextCandidate)
        assertEquals(setOf(key(bottom), key(top)), executor.lockedUnreadSessionKeys)
        assertTrue(executor.initialUnreadGateSwipeCompleted)

        val admission = executor.evaluateListSnapshot(
            snapshot(bottom, top),
            wasWaitingForUnread = false,
            maxNoProgressScrolls = 2
        )
        assertEquals(PrivateMessagesUnreadAdmissionDecision.CONTINUE_BOTTOM_POSITIONING, admission.unreadAdmissionDecision)
        assertEquals(setOf(key(bottom), key(top)), executor.lockedUnreadSessionKeys)
        assertEquals(null, admission.nextCandidate)

        executor.phase = SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP
        executor.lockedUnreadSetFinalized = true
        val scan = executor.evaluateListSnapshot(
            snapshot(top, bottom),
            wasWaitingForUnread = false,
            maxNoProgressScrolls = 2
        )
        assertEquals(null, scan.unreadAdmissionDecision)
        assertEquals(bottom, scan.nextCandidate)
        assertTrue(scan.unreadAuditChanged)
        assertEquals(scan.structuralFingerprint, executor.evaluateListSnapshot(
            snapshot(top, bottom),
            wasWaitingForUnread = false,
            maxNoProgressScrolls = 2
        ).structuralFingerprint)
    }


    @Test
    fun startupAdmitsCurrentUnreadBeforeAnyTopProofButWaitsForReadBoundaryToSelect() {
        val executor = PrivateMessagesTraversalTaskExecutor()
        val unread = candidate(0, "Unread", ChatUnreadStatus.UNREAD)
        val read = candidate(1, "Read suffix", ChatUnreadStatus.READ)
        val first = executor.evaluateListSnapshot(snapshot(unread), false, 2)
        assertEquals(PrivateMessagesUnreadAdmissionDecision.CONTINUE_BOTTOM_POSITIONING, first.unreadAdmissionDecision)
        assertEquals(null, first.nextCandidate)
        assertEquals(setOf(key(unread)), executor.lockedUnreadSessionKeys)
        assertTrue(executor.initialUnreadGateSwipeCompleted)
        assertFalse(executor.atTop)
        assertFalse(executor.lockedUnreadSetFinalized)
        val suffix = snapshot(read)
        assertEquals(PrivateMessagesUnreadAdmissionDecision.WAIT_FOR_UNREAD_BOUNDARY_CONFIRMATION,
            executor.evaluateListSnapshot(suffix, false, 2).unreadAdmissionDecision)
        assertEquals(PrivateMessagesUnreadAdmissionDecision.UNREAD_BOUNDARY_CONFIRMED,
            executor.evaluateListSnapshot(suffix, false, 2).unreadAdmissionDecision)
        assertTrue(executor.lockedUnreadSetFinalized)
        assertFalse(executor.atTop)
        executor.pendingScrollBaseline = executor.scrollPositionKeys(suffix)
        executor.pendingScrollToTop = true
        assertEquals(unread, executor.evaluateListSnapshot(snapshot(unread), false, 2).nextCandidate)
    }

    @Test
    fun listSnapshotEvaluationDoesNotRetireAttemptedRowsBeforeVerifiedNewRound() {
        val executor = PrivateMessagesTraversalTaskExecutor()
        executor.executionState = SessionManagerState.WAITING_FOR_UNREAD
        executor.phase = SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP
        executor.atTop = true
        val alreadyAttempted = candidate(0, "Already attempted", ChatUnreadStatus.UNREAD)
        val newlyVisible = candidate(1, "New C", ChatUnreadStatus.UNREAD)
        executor.attemptedSessionKeys += key(alreadyAttempted)
        executor.lockedUnreadSessionKeys += key(alreadyAttempted)
        executor.lockedUnreadSetFinalized = true

        val evaluation = executor.evaluateListSnapshot(
            snapshot(alreadyAttempted, newlyVisible),
            wasWaitingForUnread = true,
            maxNoProgressScrolls = 2
        )

        assertTrue(evaluation.wasWaitingForUnread)
        assertTrue(evaluation.explicitUnreadWhileWaiting)
        // Merely observing C is not permission to abandon A's original-round receipt.
        assertEquals(setOf(key(alreadyAttempted)), executor.attemptedSessionKeys)
        assertEquals(setOf(key(alreadyAttempted)), executor.lockedUnreadSessionKeys)
        assertEquals(null, evaluation.nextCandidate)
        assertTrue(key(newlyVisible) !in executor.lockedUnreadSessionKeys)
    }

    @Test
    fun listSnapshotEvaluationConsumesViewportScrollAndBoundaryEvidenceOnce() {
        val executor = PrivateMessagesTraversalTaskExecutor()
        executor.phase = SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP
        val previous = candidate(0, "Previous", ChatUnreadStatus.UNREAD, top = 100)
        val current = candidate(0, "Current", ChatUnreadStatus.UNREAD, top = 350)
        executor.pendingScrollBaseline = executor.visibleSessionKeys(snapshot(previous))
        executor.pendingScrollToTop = true

        val evaluation = executor.evaluateListSnapshot(
            snapshot(current),
            wasWaitingForUnread = false,
            maxNoProgressScrolls = 2
        )

        assertEquals(PrivateMessagesScrollObservationDecision.TOP_VIEWPORT_CHANGED, evaluation.scrollDecision)
        assertEquals(null, executor.pendingScrollBaseline)
        assertFalse(executor.atTop)
        assertEquals(executor.visibleSessionKeys(snapshot(current)), evaluation.visibleKeys)
    }

    @Test
    fun unreadEvidenceAccumulatesAccordingToPositioningAndFinalizationPhase() {
        val executor = PrivateMessagesTraversalTaskExecutor()
        fun assertInboxEvidence(hadUnread: Boolean, stateUnknown: Boolean) {
            assertEquals(hadUnread, executor.normalInboxHadUnread)
            assertEquals(stateUnknown, executor.normalInboxUnreadStateUnknown)
        }
        val unread = candidate(0, "Unread", ChatUnreadStatus.UNREAD)
        val unknown = candidate(1, "Unknown", ChatUnreadStatus.UNKNOWN)

        executor.recordViewportUnreadEvidence(snapshot(unread), receivedGreetingsActive = false)
        assertInboxEvidence(hadUnread = true, stateUnknown = false)

        executor.normalInboxHadUnread = false
        executor.recordViewportUnreadEvidence(snapshot(unknown), receivedGreetingsActive = false)
        assertInboxEvidence(hadUnread = false, stateUnknown = true)

        executor.normalInboxUnreadStateUnknown = false
        executor.lockedUnreadSetFinalized = true
        executor.recordViewportUnreadEvidence(snapshot(unread), receivedGreetingsActive = false)
        assertFalse(executor.normalInboxHadUnread)
        executor.recordViewportUnreadEvidence(snapshot(unknown), receivedGreetingsActive = false)
        assertTrue(executor.normalInboxUnreadStateUnknown)

        executor.phase = SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP
        executor.normalInboxHadUnread = false
        executor.normalInboxUnreadStateUnknown = false
        executor.recordViewportUnreadEvidence(snapshot(unread, unknown), receivedGreetingsActive = false)
        assertInboxEvidence(hadUnread = true, stateUnknown = true)

        executor.normalInboxHadUnread = false
        executor.normalInboxUnreadStateUnknown = false
        executor.recordViewportUnreadEvidence(snapshot(unread, unknown), receivedGreetingsActive = true)
        assertInboxEvidence(hadUnread = false, stateUnknown = false)
    }

    @Test
    fun scrollObservationOwnsProgressAndBoundaryTransitions() {
        val executor = PrivateMessagesTraversalTaskExecutor()
        val visible = listOf("row-a@0,0,100,80")
        val moved = listOf("row-b@0,80,100,160")

        executor.pendingScrollBaseline = visible
        executor.pendingScrollToTop = true
        assertEquals(
            PrivateMessagesScrollObservationDecision.TOP_VIEWPORT_CHANGED,
            executor.consumePendingScrollObservation(moved, maxNoProgressScrolls = 2)
        )
        assertEquals(0, executor.noProgressScrollCount)
        assertFalse(executor.atTop)
        assertEquals(null, executor.pendingScrollBaseline)

        executor.pendingScrollBaseline = visible
        executor.pendingScrollToTop = true
        assertEquals(
            PrivateMessagesScrollObservationDecision.TOP_NO_PROGRESS_RETRY,
            executor.consumePendingScrollObservation(visible, maxNoProgressScrolls = 2)
        )
        executor.pendingScrollBaseline = visible
        executor.pendingScrollToTop = true
        executor.atTop = true
        assertEquals(
            PrivateMessagesScrollObservationDecision.TOP_BOUNDARY_CANDIDATE,
            executor.consumePendingScrollObservation(visible, maxNoProgressScrolls = 2)
        )
        // Reaching the boundary candidate does not itself alter the pre-existing atTop flag.
        assertTrue(executor.atTop)

        executor.phase = SessionListTraversalPhase.POSITIONING_AT_BOTTOM
        executor.noProgressScrollCount = 0
        executor.pendingScrollBaseline = visible
        executor.pendingScrollToTop = false
        assertEquals(
            PrivateMessagesScrollObservationDecision.BOTTOM_NO_PROGRESS,
            executor.consumePendingScrollObservation(visible, maxNoProgressScrolls = 2)
        )
        executor.pendingScrollBaseline = visible
        assertEquals(
            PrivateMessagesScrollObservationDecision.BOTTOM_BOUNDARY_CANDIDATE,
            executor.consumePendingScrollObservation(visible, maxNoProgressScrolls = 2)
        )

        executor.phase = SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP
        executor.pendingScrollBaseline = visible
        assertEquals(
            PrivateMessagesScrollObservationDecision.BOTTOM_VIEWPORT_CHANGED,
            executor.consumePendingScrollObservation(moved, maxNoProgressScrolls = 2)
        )
        assertEquals(
            PrivateMessagesScrollObservationDecision.NO_PENDING_SCROLL,
            executor.consumePendingScrollObservation(moved, maxNoProgressScrolls = 2)
        )
    }

    @Test
    fun unrequestedViewportChangeInvalidatesScanPositionButKeepsProcessedIdentities() {
        val executor = PrivateMessagesTraversalTaskExecutor()
        executor.phase = SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP
        executor.lastStableSessionListVisibleKeys = listOf("old-viewport")
        executor.attemptedSessionKeys += "already-processed"
        executor.noProgressScrollCount = 2
        executor.sessionListStabilityRetryCount = 1
        val unread = candidate(0, "New unread", ChatUnreadStatus.UNREAD)

        val changed = executor.reconcileUnrequestedViewportChange(
            hadPendingScrollBaseline = false,
            wasWaitingForUnread = false,
            visibleKeys = listOf("new-viewport"),
            snapshot = snapshot(unread)
        )

        assertTrue(changed)
        assertEquals(SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP, executor.phase)
        assertEquals(listOf("old-viewport"), executor.lastStableSessionListVisibleKeys)
        assertFalse(executor.atTop)
        assertEquals(0, executor.noProgressScrollCount)
        assertEquals(0, executor.sessionListStabilityRetryCount)
        assertTrue(executor.normalInboxHadUnread)
        assertEquals(setOf("already-processed"), executor.attemptedSessionKeys)
    }

    @Test
    fun expectedSessionReturnViewportChangeKeepsBottomToTopScanPosition() {
        val executor = PrivateMessagesTraversalTaskExecutor()
        val previous = candidate(0, "Processed", ChatUnreadStatus.READ, top = 100)
        val next = candidate(1, "Next unread", ChatUnreadStatus.UNREAD, top = 400)
        executor.phase = SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP
        executor.lockedUnreadSetFinalized = true
        executor.lastStableSessionListVisibleKeys = executor.visibleSessionKeys(snapshot(previous))
        executor.attemptedSessionKeys += key(previous)

        val evaluation = executor.evaluateListSnapshot(
            snapshot(previous, next),
            wasWaitingForUnread = false,
            maxNoProgressScrolls = 2,
            allowExpectedSessionReturnViewportChange = true
        )

        assertFalse(evaluation.viewportPositionInvalidated)
        assertEquals(SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP, executor.phase)
        assertEquals(next, evaluation.nextCandidate)
    }

    @Test
    fun localRowReflowAndCardInsertionKeepConfirmedUnreadBoundaryAndCursor() {
        val executor = executorForLockedUnreadScan()
        val done = candidate(0, "Already processed", ChatUnreadStatus.READ, top = 100)
        val pending = candidate(1, "Pending unread", ChatUnreadStatus.UNREAD, top = 300)
        val before = snapshot(done, pending).copy(
            windowGeneration = 1L,
            chatListCollectionRowCount = 67,
            chatListVisibleCollectionRows = (5..14).toList(),
            chatListCanScrollForward = true,
            chatListCanScrollBackward = true
        )
        executor.attemptedSessionKeys += key(done)
        executor.lockedUnreadSessionKeys += setOf(key(done), key(pending))
        executor.recordVerifiedViewport(before)
        val moved = candidate(3, "Pending unread", ChatUnreadStatus.UNREAD, top = 340)
        val refreshed = before.copy(
            chatListCollectionRowCount = 68,
            chatListVisibleCollectionRows = (6..15).toList(),
            chatListCandidates = listOf(candidate(2, "Already processed", ChatUnreadStatus.READ, top = 140), moved)
        )
        val result = executor.evaluateListSnapshot(refreshed, false, 2)
        assertFalse(result.viewportPositionInvalidated)
        assertEquals(moved, result.nextCandidate)
        assertEquals(SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP, executor.phase)
        assertTrue(executor.lockedUnreadSetFinalized)
        assertEquals(setOf(key(done)), executor.attemptedSessionKeys)
        assertEquals(setOf(key(done), key(pending)), executor.lockedUnreadSessionKeys)

        // Reordering within the same independently observed collection range is
        // a local content mutation, not a reason to restart the downward search.
        val reordered = refreshed.copy(chatListCandidates = listOf(
            candidate(2, "Pending unread", ChatUnreadStatus.UNREAD, top = 140),
            candidate(3, "Already processed", ChatUnreadStatus.READ, top = 340)
        ))
        val afterReorder = executor.evaluateListSnapshot(reordered, false, 2)
        assertFalse(afterReorder.viewportPositionInvalidated)
        assertEquals("Pending unread", afterReorder.nextCandidate?.nameText)
        assertEquals(SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP, executor.phase)
    }

    @Test
    fun unassociatedCollectionPositionCannotSelectOrReplaceCheckpointBeforeRecovery() {
        val executor = executorForLockedUnreadScan()
        val pending = candidate(1, "Pending", ChatUnreadStatus.UNREAD)
        val old = snapshot(pending).copy(
            windowGeneration = 1L,
            chatListCollectionRowCount = 67,
            chatListVisibleCollectionRows = (13..22).toList(),
            chatListCanScrollForward = true,
            chatListCanScrollBackward = true
        )
        executor.lockedUnreadSessionKeys += key(pending)
        executor.attemptedSessionKeys += "processed"
        executor.recordVerifiedViewport(old)
        val other = candidate(0, "Unassociated", ChatUnreadStatus.UNREAD)
        val fresh = old.copy(
            chatListCandidates = listOf(other),
            chatListVisibleCollectionRows = (0..7).toList(),
            chatListCanScrollBackward = false
        )
        val decision = executor.evaluateListSnapshot(fresh, false, 2)
        assertTrue(decision.viewportPositionInvalidated)
        assertEquals(null, decision.nextCandidate)
        assertEquals(null, decision.unreadAdmissionDecision)
        assertFalse(executor.atTop)
        assertEquals(executor.visibleSessionKeys(old), executor.checkpoint().lastStableVisibleKeys)
        assertEquals(SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP, executor.phase)
        assertEquals(setOf(key(pending)), executor.lockedUnreadSessionKeys)
        assertEquals(setOf("processed"), executor.attemptedSessionKeys)
        // Page recovery must not accept a disconnected position as the scan origin.
        executor.beginScanContinuityRecovery()
        val positioning = executor.evaluateListSnapshot(fresh, false, 2)
        assertFalse(positioning.viewportPositionInvalidated)
        assertEquals(null, positioning.nextCandidate)
        assertTrue(executor.scanContinuityRecoveryPending)
        assertEquals(executor.visibleSessionKeys(old), executor.checkpoint().lastStableVisibleKeys)
    }

    @Test
    fun collectionIndexShiftWithoutNewIdentityAndReverseMovementAreNotScrollProgress() {
        val executor = PrivateMessagesTraversalTaskExecutor()
        val row = candidate(0, "Same", ChatUnreadStatus.UNREAD)
        val before = snapshot(row).copy(
            windowGeneration = 1L,
            chatListCollectionRowCount = 67,
            chatListVisibleCollectionRows = (5..14).toList(),
            chatListCanScrollForward = true,
            chatListCanScrollBackward = true
        )
        val insertedCard = before.copy(
            chatListCollectionRowCount = 68,
            chatListVisibleCollectionRows = (6..15).toList(),
            chatListCandidates = listOf(candidate(1, "Same", ChatUnreadStatus.UNREAD, top = 250))
        )
        executor.pendingScrollBaseline = executor.scrollPositionKeys(before)
        assertEquals(PrivateMessagesScrollObservationDecision.BOTTOM_NO_PROGRESS,
            executor.consumePendingScrollObservation(executor.scrollPositionKeys(insertedCard), 2, false))
        executor.pendingScrollBaseline = executor.scrollPositionKeys(before)
        executor.pendingScrollToTop = true
        val reverse = before.copy(
            chatListVisibleCollectionRows = (13..22).toList(),
            chatListCandidates = listOf(candidate(2, "Other", ChatUnreadStatus.UNREAD))
        )
        assertEquals(PrivateMessagesScrollObservationDecision.POSITION_UNVERIFIED,
            executor.consumePendingScrollObservation(executor.scrollPositionKeys(reverse), 2, false))
        assertEquals(null, executor.pendingScrollBaseline)
    }

    @Test
    fun collectionGapInRequestedDirectionIsNotProofOfScanContinuity() {
        val executor = PrivateMessagesTraversalTaskExecutor()
        val before = snapshot(candidate(0, "Original", ChatUnreadStatus.UNREAD)).copy(
            windowGeneration = 1L,
            chatListCollectionRowCount = 67,
            chatListVisibleCollectionRows = (20..29).toList(),
            chatListCanScrollForward = true,
            chatListCanScrollBackward = true
        )
        val gap = before.copy(
            chatListVisibleCollectionRows = (5..14).toList(),
            chatListCandidates = listOf(candidate(1, "After gap", ChatUnreadStatus.UNREAD))
        )
        executor.pendingScrollBaseline = executor.scrollPositionKeys(before)
        executor.pendingScrollToTop = true
        assertEquals(PrivateMessagesScrollObservationDecision.POSITION_UNVERIFIED,
            executor.consumePendingScrollObservation(executor.scrollPositionKeys(gap), 2, false))
        assertEquals(null, executor.pendingScrollBaseline)
    }

    @Test
    fun verifiedChatReturnKeepsDirectionButRevokesOldTopEvidence() {
        val executor = PrivateMessagesTraversalTaskExecutor().apply {
            initialUnreadGateSwipeCompleted = true
            lockedUnreadSetFinalized = true
            phase = SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP
            atTop = true
        }
        val previous = candidate(0, "Processed", ChatUnreadStatus.READ)
        val next = candidate(1, "Remaining", ChatUnreadStatus.UNREAD)
        executor.recordVerifiedViewport(snapshot(previous))
        executor.attemptedSessionKeys += key(previous)
        executor.lockedUnreadSessionKeys += setOf(key(previous), key(next))
        val fresh = snapshot(previous, next).copy(
            windowGeneration = 1L,
            chatListCollectionRowCount = 67,
            chatListVisibleCollectionRows = (5..14).toList(),
            chatListCanScrollForward = true,
            chatListCanScrollBackward = true
        )
        val result = executor.evaluateListSnapshot(fresh, false, 2,
            allowExpectedSessionReturnViewportChange = true)
        assertFalse(result.viewportPositionInvalidated)
        assertFalse(executor.atTop)
        assertEquals(next, result.nextCandidate)
        assertEquals(SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP, executor.phase)
        assertEquals(setOf(key(previous)), executor.attemptedSessionKeys)
        assertTrue(executor.lockedUnreadSetFinalized)
    }

    @Test
    fun candidateSelectionKeepsBottomToTopOrderAndFrozenUnreadMembership() {
        val executor = PrivateMessagesTraversalTaskExecutor()
        val top = candidate(0, "Top", ChatUnreadStatus.UNREAD, top = 100)
        val bottom = candidate(1, "Bottom", ChatUnreadStatus.UNREAD, top = 400)
        val read = candidate(2, "Read", ChatUnreadStatus.READ, top = 700)
        val candidates = listOf(top, bottom, read)

        assertEquals(bottom, executor.selectNextCandidate(candidates))
        executor.attemptedSessionKeys += key(bottom)
        assertEquals(top, executor.selectNextCandidate(candidates))
        assertEquals(null, executor.selectNextCandidate(candidates, lockedIdentityKeys = setOf(key(read))))
        assertEquals(top, executor.selectNextCandidate(candidates, lockedIdentityKeys = setOf(key(top))))
    }

    @Test
    fun mixedBadgeRowRemainsPendingAcrossReadBoundaryAndReturnTraversal() {
        val executor = executorAfterUnreadGate()
        val known = candidate(0, "Known", ChatUnreadStatus.UNREAD)
        val edge = candidate(1, "Edge", ChatUnreadStatus.UNKNOWN, badgePresent = true)
        val mixed = executor.evaluateListSnapshot(snapshot(known, edge), false, 2)
        assertEquals(PrivateMessagesUnreadAdmissionDecision.CONTINUE_BOTTOM_POSITIONING, mixed.unreadAdmissionDecision)
        assertEquals(null, mixed.nextCandidate)
        val suffix = snapshot(candidate(2, "Read", ChatUnreadStatus.READ), candidate(3, "Read2", ChatUnreadStatus.READ))
        assertEquals(PrivateMessagesUnreadAdmissionDecision.WAIT_FOR_UNREAD_BOUNDARY_CONFIRMATION,
            executor.evaluateListSnapshot(suffix, false, 2).unreadAdmissionDecision)
        assertEquals(PrivateMessagesUnreadAdmissionDecision.UNREAD_BOUNDARY_CONFIRMED,
            executor.evaluateListSnapshot(suffix, false, 2).unreadAdmissionDecision)
        assertTrue(executor.unresolvedIncompleteUnreadKeys.isNotEmpty())
        executor.pendingScrollBaseline = executor.visibleSessionKeys(suffix)
        executor.pendingScrollToTop = true
        assertEquals(known, executor.evaluateListSnapshot(snapshot(known, edge), false, 2).nextCandidate)
    }

    @Test
    fun boundaryPhaseDoesNotExposeCandidateUntilReadSuffixIsStable() {
        val executor = executorAfterUnreadGate()
        val unread = candidate(0, "Unread", ChatUnreadStatus.UNREAD, top = 100)
        val read = candidate(1, "Read", ChatUnreadStatus.READ, top = 400)

        val first = executor.evaluateListSnapshot(snapshot(unread, read), false, 2)
        assertEquals(
            PrivateMessagesUnreadAdmissionDecision.CONTINUE_BOTTOM_POSITIONING,
            first.unreadAdmissionDecision
        )
        assertEquals(null, first.nextCandidate)

        val boundaryCandidate = executor.evaluateListSnapshot(snapshot(read), false, 2)
        assertEquals(
            PrivateMessagesUnreadAdmissionDecision.WAIT_FOR_UNREAD_BOUNDARY_CONFIRMATION,
            boundaryCandidate.unreadAdmissionDecision
        )
        assertEquals(null, boundaryCandidate.nextCandidate)

        val confirmed = executor.evaluateListSnapshot(snapshot(read), false, 2)
        assertEquals(
            PrivateMessagesUnreadAdmissionDecision.UNREAD_BOUNDARY_CONFIRMED,
            confirmed.unreadAdmissionDecision
        )
        assertEquals(SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP, executor.phase)
        assertEquals(null, confirmed.nextCandidate)
    }

    @Test
    fun executionerOwnsCurrentSessionContextAndClearsItAtResetBoundary() {
        val executor = PrivateMessagesTraversalTaskExecutor()
        val selected = candidate(3, "Selected session", ChatUnreadStatus.UNREAD)

        executor.executionState = SessionManagerState.OPENING_SESSION
        executor.beginSession(
            candidate = selected,
            sessionKey = key(selected),
            windowKey = "window-3"
        )
        executor.setSessionReadCaptured(true)

        assertEquals(SessionManagerState.OPENING_SESSION, executor.executionState)
        assertEquals(key(selected), executor.currentSessionKey)
        assertEquals("Selected session", executor.currentSessionName)
        assertEquals(selected, executor.currentSessionCandidate)
        assertTrue(executor.currentSessionReadCaptured)
        assertEquals("window-3", executor.currentSessionWindowKey)

        executor.reset()

        assertEquals(SessionManagerState.STOPPED, executor.executionState)
        assertEquals(null, executor.currentSessionKey)
        assertEquals(null, executor.currentSessionName)
        assertEquals(null, executor.currentSessionCandidate)
        assertFalse(executor.currentSessionReadCaptured)
        assertEquals(null, executor.currentSessionWindowKey)
    }

    @Test
    fun returnedInboxResetClearsOnlyTheNewPassStateAndKeepsRunAuditHistory() {
        val executor = PrivateMessagesTraversalTaskExecutor()
        executor.phase = SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP
        executor.atTop = true
        executor.initialUnreadGateSwipeCompleted = true
        executor.initialInboxPositionCheckCompleted = false
        executor.attemptedSessionKeys += "attempted"
        executor.lockedUnreadSessionKeys += "locked"
        executor.lockedUnreadSetFinalized = true
        executor.pendingScrollBaseline = listOf("baseline")
        executor.pendingScrollToTop = true
        executor.lastStableSessionListVisibleKeys = listOf("stable")
        executor.normalInboxHadUnread = true
        executor.normalInboxUnreadStateUnknown = true
        executor.pendingBoundaryConfirmationKeys = listOf("boundary")
        executor.boundaryStabilityConfirmationCount = 1
        executor.capturedSessionListFingerprints += "audit"

        executor.resetSelectionForNewPass()

        assertEquals(SessionListTraversalPhase.POSITIONING_AT_BOTTOM, executor.phase)
        assertFalse(executor.atTop)
        assertTrue(executor.initialInboxPositionCheckCompleted)
        assertTrue(executor.initialUnreadGateSwipeCompleted)
        assertTrue(executor.attemptedSessionKeys.isEmpty())
        assertTrue(executor.lockedUnreadSessionKeys.isEmpty())
        assertFalse(executor.lockedUnreadSetFinalized)
        assertEquals(null, executor.pendingScrollBaseline)
        assertFalse(executor.pendingScrollToTop)
        assertEquals(null, executor.lastStableSessionListVisibleKeys)
        assertFalse(executor.normalInboxHadUnread)
        assertFalse(executor.normalInboxUnreadStateUnknown)
        assertEquals(listOf("boundary"), executor.pendingBoundaryConfirmationKeys)
        assertEquals(1, executor.boundaryStabilityConfirmationCount)
        assertEquals(setOf("audit"), executor.capturedSessionListFingerprints)
    }

    @Test
    fun pollingWakeupUsesExistingUnreadUnknownViewportLatch() {
        val executor = PrivateMessagesTraversalTaskExecutor()
        val unknown = candidate(0, "Alice", ChatUnreadStatus.UNKNOWN, top = 100)
        val explicit = candidate(0, "Alice", ChatUnreadStatus.READ, top = 100)
        val different = candidate(1, "Bob", ChatUnreadStatus.READ, top = 100)

        assertTrue(executor.observeUnreadBlockers(snapshot(unknown)))
        assertTrue(executor.observeUnreadBlockers(snapshot(different)))
        assertTrue(executor.unresolvedUnknownUnreadKeys.isNotEmpty())
        assertFalse(executor.observeUnreadBlockers(snapshot(explicit)))
        assertTrue(executor.unresolvedUnknownUnreadKeys.isEmpty())
    }

    @Test
    fun newPollingRoundRetiresOnlyRoundSelectionAndRequiresFreshAdmission() {
        val executor = PrivateMessagesTraversalTaskExecutor()
        executor.initialInboxPositionCheckCompleted = true
        executor.initialUnreadGateSwipeCompleted = true
        executor.lockedUnreadSetFinalized = true
        executor.attemptedSessionKeys += "old-attempt"
        executor.lockedUnreadSessionKeys += "old-unread"
        executor.ambiguousSessionIdentityKeys += "run-blocked"
        executor.pendingBoundaryConfirmationKeys = listOf("old-boundary")
        executor.capturedSessionListFingerprints += "prior-round-viewport"
        executor.prepareConfirmedSendReturnCheckpoint(runGeneration = executor.checkpointRunGeneration, sendConfirmationId = "verified-send", observedVisit = true, currentSessionKey = null)
        executor.prepareConfirmedSendReturnCheckpoint(runGeneration = 7L, sendConfirmationId = null, observedVisit = true, currentSessionKey = null)
        executor.prepareConfirmedSendReturnCheckpoint(runGeneration = executor.checkpointRunGeneration, sendConfirmationId = executor.checkpointLastSuccessfulTaskId, observedVisit = false, currentSessionKey = "old-cursor")

        executor.renewExhaustedPrivateSelection()

        assertFalse(executor.initialInboxPositionCheckCompleted)
        assertFalse(executor.initialUnreadGateSwipeCompleted)
        assertFalse(executor.lockedUnreadSetFinalized)
        assertTrue(executor.attemptedSessionKeys.isEmpty())
        assertTrue(executor.lockedUnreadSessionKeys.isEmpty())
        assertEquals(null, executor.pendingBoundaryConfirmationKeys)
        assertTrue("Prior-round captures cannot suppress new-cycle sampling",
            executor.capturedSessionListFingerprints.isEmpty())
        assertEquals(null, executor.checkpointNextCursorKey)
        assertEquals(setOf("run-blocked"), executor.ambiguousSessionIdentityKeys)
        assertEquals("verified-send", executor.checkpointLastSuccessfulTaskId)
        assertEquals(7L, executor.checkpointRunGeneration)
    }

    @Test
    fun resumedPrivateRoundPreservesOldSelectionWhileNewRoundAdmitsNewC() {
        val executor = PrivateMessagesTraversalTaskExecutor()
        val a = candidate(0, "Old A", ChatUnreadStatus.READ)
        val b = candidate(1, "Old B", ChatUnreadStatus.READ)
        val c = candidate(2, "New C", ChatUnreadStatus.UNREAD)
        val staleViewport = executor.visibleSessionKeys(snapshot(a, b))
        executor.initialUnreadGateSwipeCompleted = true
        executor.phase = SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP
        executor.lockedUnreadSetFinalized = true
        executor.attemptedSessionKeys += setOf(key(a), key(b))
        executor.lockedUnreadSessionKeys += setOf(key(a), key(b))
        executor.capturedSessionListFingerprints += "old-snapshot-capture"
        executor.lastStableSessionListVisibleKeys = staleViewport
        executor.prepareConfirmedSendReturnCheckpoint(runGeneration = 42L, sendConfirmationId = null, observedVisit = true, currentSessionKey = null)
        executor.prepareConfirmedSendReturnCheckpoint(runGeneration = executor.checkpointRunGeneration, sendConfirmationId = "confirmed-a-or-b-receipt", observedVisit = true, currentSessionKey = null)
        executor.prepareConfirmedSendReturnCheckpoint(runGeneration = executor.checkpointRunGeneration, sendConfirmationId = executor.checkpointLastSuccessfulTaskId, observedVisit = false, currentSessionKey = key(b))

        // A verified return from greetings is still the SAME round; old gesture
        // and boundary samples, unlike business progress, are never reusable.
        executor.pendingScrollBaseline = staleViewport
        executor.pendingScrollToTop = true
        executor.pendingBoundaryConfirmationKeys = staleViewport
        executor.pendingBoundaryConfirmationToTop = true
        executor.noProgressScrollCount = 2
        executor.resumeAfterReturnedInbox()
        assertEquals(null, executor.pendingScrollBaseline)
        assertFalse(executor.pendingScrollToTop)
        assertEquals(null, executor.pendingBoundaryConfirmationKeys)
        assertFalse(executor.pendingBoundaryConfirmationToTop)
        assertEquals(0, executor.noProgressScrollCount)
        assertEquals(staleViewport, executor.lastStableSessionListVisibleKeys)
        assertEquals(setOf(key(a), key(b)), executor.attemptedSessionKeys)
        assertEquals(setOf(key(a), key(b)), executor.lockedUnreadSessionKeys)
        assertEquals(setOf("old-snapshot-capture"), executor.capturedSessionListFingerprints)
        assertEquals(key(b), executor.checkpointNextCursorKey)
        assertEquals(null, executor.selectNextCandidate(
            snapshot(a, b, c).chatListCandidates, executor.lockedUnreadSessionKeys
        ))

        // Only a separately verified next-round entry retires frozen membership.
        executor.renewExhaustedPrivateSelection()
        assertTrue(executor.attemptedSessionKeys.isEmpty())
        assertTrue(executor.lockedUnreadSessionKeys.isEmpty())
        assertTrue(executor.capturedSessionListFingerprints.isEmpty())
        assertFalse(executor.lockedUnreadSetFinalized)
        assertEquals("confirmed-a-or-b-receipt", executor.checkpointLastSuccessfulTaskId)
        assertEquals(42L, executor.checkpointRunGeneration)
        assertEquals(null, executor.checkpointNextCursorKey)

        // A/B are read; C arrives unread. The confirmed-top observation admits C immediately.
        assertEquals(PrivateMessagesUnreadAdmissionDecision.CONTINUE_BOTTOM_POSITIONING,
            executor.evaluateUnreadAdmission(snapshot(a, b, c)))
        assertEquals(setOf(key(c)), executor.lockedUnreadSessionKeys)
        assertTrue(executor.initialUnreadGateSwipeCompleted)
        assertEquals(PrivateMessagesUnreadAdmissionDecision.CONTINUE_BOTTOM_POSITIONING,
            executor.evaluateUnreadAdmission(snapshot(a, b, c)))
        assertEquals(setOf(key(c)), executor.lockedUnreadSessionKeys)
        executor.phase = SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP
        executor.lockedUnreadSetFinalized = true
        val next = executor.evaluateListSnapshot(snapshot(a, b, c), false, 2)
        assertEquals(c, next.nextCandidate)
        assertTrue(executor.capturedSessionListFingerprints.add(next.structuralFingerprint))
        assertFalse("A viewport is captured only once within the NEW round",
            executor.capturedSessionListFingerprints.add(next.structuralFingerprint))
        assertEquals("confirmed-a-or-b-receipt", executor.checkpoint().lastSuccessfulTaskId)
    }

    @Test
    fun unknownUnreadBlocksNewRoundWithoutClearingPreviousCursor() {
        val executor = PrivateMessagesTraversalTaskExecutor()
        executor.attemptedSessionKeys += "previously-attempted"
        executor.lockedUnreadSessionKeys += "previously-frozen"
        executor.capturedSessionListFingerprints += "previous-viewport"
        executor.prepareConfirmedSendReturnCheckpoint(runGeneration = executor.checkpointRunGeneration, sendConfirmationId = "previous-confirmed-send", observedVisit = true, currentSessionKey = null)
        executor.normalInboxUnreadStateUnknown = true
        executor.unresolvedUnknownUnreadKeys += "unresolved"

        assertTrue(runCatching { executor.renewExhaustedPrivateSelection() }.isFailure)
        assertEquals(setOf("previously-attempted"), executor.attemptedSessionKeys)
        assertEquals(setOf("previously-frozen"), executor.lockedUnreadSessionKeys)
        assertEquals(setOf("previous-viewport"), executor.capturedSessionListFingerprints)
        assertEquals(setOf("unresolved"), executor.unresolvedUnknownUnreadKeys)
        assertEquals("previous-confirmed-send", executor.checkpointLastSuccessfulTaskId)
    }

    @Test
    fun timedPollingRoundCollectsUnreadAndStopsAtConfirmedReadViewport() {
        val executor = PrivateMessagesTraversalTaskExecutor()
        val visibleRead = candidate(0, "Visible read A", ChatUnreadStatus.READ)
        val initialUnread = candidate(1, "Visible unread B", ChatUnreadStatus.UNREAD)
        val offscreenUnread = candidate(2, "Offscreen unread C", ChatUnreadStatus.UNREAD)
        val furtherRead = candidate(3, "Further read D", ChatUnreadStatus.READ)

        executor.atTop = true
        assertEquals(PrivateMessagesUnreadAdmissionDecision.WAIT_FOR_UNREAD_BOUNDARY_CONFIRMATION,
            executor.evaluateUnreadAdmission(snapshot(visibleRead)))
        assertEquals(PrivateMessagesUnreadAdmissionDecision.NO_UNREAD,
            executor.evaluateUnreadAdmission(snapshot(visibleRead)))
        executor.renewExhaustedPrivateSelection()
        assertFalse(executor.incompleteUnreadRelocationActive)
        executor.atTop = true

        // Collect unread evidence from the very first verified top snapshot.
        executor.recordViewportUnreadEvidence(snapshot(visibleRead, initialUnread), false)
        assertEquals(PrivateMessagesUnreadAdmissionDecision.CONTINUE_BOTTOM_POSITIONING,
            executor.evaluateUnreadAdmission(snapshot(visibleRead, initialUnread)))
        assertEquals(setOf(key(initialUnread)), executor.lockedUnreadSessionKeys)
        assertFalse(executor.lockedUnreadSetFinalized)

        executor.atTop = false
        executor.recordViewportUnreadEvidence(snapshot(offscreenUnread), false)
        assertEquals(PrivateMessagesUnreadAdmissionDecision.CONTINUE_BOTTOM_POSITIONING,
            executor.evaluateUnreadAdmission(snapshot(offscreenUnread)))
        assertEquals(setOf(key(initialUnread), key(offscreenUnread)), executor.lockedUnreadSessionKeys)
        assertTrue(executor.normalInboxHadUnread)

        // The read viewport stops the search after independent stable observations.
        executor.recordViewportUnreadEvidence(snapshot(furtherRead), false)
        assertEquals(PrivateMessagesUnreadAdmissionDecision.WAIT_FOR_UNREAD_BOUNDARY_CONFIRMATION,
            executor.evaluateUnreadAdmission(snapshot(furtherRead)))
        assertTrue(executor.normalInboxHadUnread)
        assertFalse(executor.lockedUnreadSetFinalized)
        assertEquals(PrivateMessagesUnreadAdmissionDecision.UNREAD_BOUNDARY_CONFIRMED,
            executor.evaluateUnreadAdmission(snapshot(furtherRead)))
        assertEquals(SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP, executor.phase)
        assertTrue(executor.lockedUnreadSetFinalized)
        val evaluation = executor.evaluateListSnapshot(snapshot(offscreenUnread), false, 2)
        assertEquals(offscreenUnread, evaluation.nextCandidate)
        assertFalse(executor.incompleteUnreadRelocationActive)
    }

    @Test
    fun timedPollingCheckpointDoesNotRestoreObsoleteFullScanAndUnknownBlocksCompletion() {
        val executor = PrivateMessagesTraversalTaskExecutor()
        executor.prepareConfirmedSendReturnCheckpoint(runGeneration = executor.checkpointRunGeneration, sendConfirmationId = "confirmed-send-prior-round", observedVisit = true, currentSessionKey = null)
        executor.renewExhaustedPrivateSelection()
        executor.atTop = true
        val read = candidate(0, "Read only here", ChatUnreadStatus.READ)
        assertEquals(PrivateMessagesUnreadAdmissionDecision.WAIT_FOR_UNREAD_BOUNDARY_CONFIRMATION,
            executor.evaluateUnreadAdmission(snapshot(read)))

        val saved = executor.checkpoint()
        assertFalse(saved.fullListPollingRoundRequired)
        val resumed = PrivateMessagesTraversalTaskExecutor().apply {
            restore(saved.copy(fullListPollingRoundRequired = true))
        }
        assertFalse(resumed.incompleteUnreadRelocationActive)
        assertEquals("confirmed-send-prior-round", resumed.checkpointLastSuccessfulTaskId)
        assertEquals(PrivateMessagesUnreadAdmissionDecision.WAIT_FOR_UNREAD_BOUNDARY_CONFIRMATION,
            resumed.evaluateUnreadAdmission(snapshot(read)))

        val unknown = candidate(1, "Unread evidence unknown", ChatUnreadStatus.UNKNOWN)
        assertEquals(PrivateMessagesUnreadAdmissionDecision.UNKNOWN_BLOCKED,
            resumed.evaluateUnreadAdmission(snapshot(unknown)))
        assertTrue(resumed.normalInboxUnreadStateUnknown)
        assertEquals(setOf(key(unknown)), resumed.unresolvedUnknownUnreadKeys)
        assertTrue(runCatching { resumed.renewExhaustedPrivateSelection() }.isFailure)
        assertFalse(resumed.incompleteUnreadRelocationActive)
        assertEquals("confirmed-send-prior-round", resumed.checkpointLastSuccessfulTaskId)
        executor.reset()
        assertFalse(executor.incompleteUnreadRelocationActive)
    }

    @Test
    fun clampedEdgeWithoutBadgeDoesNotCreateDurableUnreadCandidate() {
        val executor = PrivateMessagesTraversalTaskExecutor()
        fun clampedEdge(unread: ChatUnreadStatus, badgePresent: Boolean = false) = candidate(
            1, "Edge", unread, top = 1540, rowHeight = 60,
            previewBoundsValid = false,
            badgePresent = badgePresent,
            previewBounds = ScreenRect(150, 1620, 620, 1600),
            previewBoundsIntersectViewport = false,
            previewBoundsFullyInsideViewport = false
        )
        val edge = clampedEdge(ChatUnreadStatus.UNKNOWN)
        val healthy = candidate(0, "Healthy", ChatUnreadStatus.UNREAD)
        assertFalse(executor.observeIncompleteUnreadEvidence(snapshot(healthy, edge)))
        assertTrue(executor.unresolvedIncompleteUnreadKeys.isEmpty())
        assertTrue(executor.ambiguousSessionIdentityKeys.isEmpty())
        assertEquals(healthy, executor.selectNextCandidate(listOf(healthy, edge)))
        assertTrue(executor.attemptedSessionKeys.isEmpty())

        // Positive badge evidence must still retain the clipped row for reinspection.
        val unreadEdge = clampedEdge(ChatUnreadStatus.UNREAD, badgePresent = true)
        assertTrue(executor.observeIncompleteUnreadEvidence(snapshot(healthy, unreadEdge)))
        assertEquals(1, executor.unresolvedIncompleteUnreadKeys.size)
        assertEquals(healthy, executor.selectNextCandidate(listOf(healthy, unreadEdge)))
        assertTrue(executor.observeIncompleteUnreadEvidence(snapshot(healthy)))
        val repaired = candidate(1, "Edge", ChatUnreadStatus.UNREAD)
        assertFalse(executor.observeIncompleteUnreadEvidence(snapshot(healthy, repaired)))
        assertTrue(executor.unresolvedIncompleteUnreadKeys.isEmpty())
        assertTrue(executor.attemptedSessionKeys.isEmpty())
    }

    @Test
    fun incompleteUnreadPrivateRowIsRetryableAndSurvivesCheckpointUntilOriginalRowRepairs() {
        val executor = PrivateMessagesTraversalTaskExecutor()
        val damaged = candidate(0, "Unread but incomplete", ChatUnreadStatus.UNREAD,
            previewBoundsValid = false)
        val damagedResult = executor.evaluateListSnapshot(snapshot(damaged), false, 2)
        assertTrue(damagedResult.incompleteUnreadEvidenceBlocked)
        assertEquals(null, damagedResult.nextCandidate)
        assertTrue("Incomplete unread is not a permanent identity conflict",
            executor.ambiguousSessionIdentityKeys.isEmpty())
        assertTrue("Never count an incomplete row as attempted", executor.attemptedSessionKeys.isEmpty())
        val checkpoint = executor.checkpoint()
        assertEquals(1, checkpoint.unresolvedIncompleteUnreadKeys.size)

        val recovered = PrivateMessagesTraversalTaskExecutor().apply { restore(checkpoint) }
        // Looking at another clean viewport must not erase the unverified row.
        assertTrue(recovered.observeIncompleteUnreadEvidence(snapshot(
            candidate(3, "Other safe row", ChatUnreadStatus.READ)
        )))
        assertTrue(runCatching { recovered.renewExhaustedPrivateSelection() }.isFailure)
        assertEquals(checkpoint.unresolvedIncompleteUnreadKeys, recovered.unresolvedIncompleteUnreadKeys)
        assertTrue(recovered.ambiguousSessionIdentityKeys.isEmpty())

        val repaired = candidate(0, "Unread but incomplete", ChatUnreadStatus.UNREAD,
            previewBoundsValid = true)
        assertFalse("The original row becomes retryable when fresh structure is complete",
            recovered.observeIncompleteUnreadEvidence(snapshot(repaired)))
        assertTrue(recovered.unresolvedIncompleteUnreadKeys.isEmpty())
        assertTrue(recovered.attemptedSessionKeys.isEmpty())
        assertEquals(repaired, recovered.selectNextCandidate(snapshot(repaired).chatListCandidates))
    }

    @Test
    fun t04IncompleteHintCannotBeRetiredByMixedWindowOrNonInboxEvidence() {
        val executor = PrivateMessagesTraversalTaskExecutor()
        val damaged = candidate(0, "Pending row", ChatUnreadStatus.UNREAD, previewBoundsValid = false)
        assertTrue(executor.observeIncompleteUnreadEvidence(snapshot(damaged)))
        val saved = executor.unresolvedIncompleteUnreadKeys.toSet()
        val repaired = candidate(1, "Pending row", ChatUnreadStatus.UNREAD)
        val stale = candidate(1, "Pending row", ChatUnreadStatus.UNREAD, windowGeneration = 2L)
        val healthy = candidate(0, "Other row", ChatUnreadStatus.READ)
        assertTrue(executor.observeIncompleteUnreadEvidence(snapshot(healthy, stale)))
        assertEquals(saved, executor.unresolvedIncompleteUnreadKeys)
        assertTrue(executor.observeIncompleteUnreadEvidence(snapshot(repaired).copy(
            pageKind = com.freedom.features.aireply.ports.ChatPageKind.CHAT_DETAIL_CANDIDATE
        )))
        assertEquals(saved, executor.unresolvedIncompleteUnreadKeys)
        assertFalse(executor.observeIncompleteUnreadEvidence(snapshot(healthy, repaired)))
        assertTrue(executor.attemptedSessionKeys.isEmpty())
    }

    @Test
    fun t04ClippedSameTitleCannotReleaseNamedIncompleteHint() {
        val executor = PrivateMessagesTraversalTaskExecutor()
        val damaged = candidate(0, "Pending row", ChatUnreadStatus.UNREAD, previewBoundsValid = false)
        assertTrue(executor.observeIncompleteUnreadEvidence(snapshot(damaged)))
        val saved = executor.unresolvedIncompleteUnreadKeys.toSet()
        val repaired = candidate(0, "Pending row", ChatUnreadStatus.UNREAD)
        val clipped = candidate(1, "Pending row", ChatUnreadStatus.READ, top = 1530,
            rowHeight = 70, clippedAtEdge = true)
        val healthy = candidate(2, "Independent row", ChatUnreadStatus.UNREAD)
        assertTrue(executor.observeIncompleteUnreadEvidence(snapshot(repaired, clipped, healthy)))
        assertEquals(saved, executor.unresolvedIncompleteUnreadKeys)
        assertTrue(executor.canContinueWithIncompleteUnread(snapshot(repaired, clipped, healthy)))
        assertTrue(executor.attemptedSessionKeys.isEmpty())
        assertFalse(executor.observeIncompleteUnreadEvidence(snapshot(repaired, healthy)))
    }

    @Test
    fun p0NamedIncompleteRowIsLocalAndNeverCompletesTheRound() {
        val executor = PrivateMessagesTraversalTaskExecutor()
        val damaged = candidate(0, "Incomplete A", ChatUnreadStatus.UNREAD, previewBoundsValid = false)
        val healthy = candidate(1, "Healthy B", ChatUnreadStatus.UNREAD)
        executor.initialUnreadGateSwipeCompleted = true
        executor.phase = SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP
        executor.lockedUnreadSetFinalized = true
        executor.lockedUnreadSessionKeys += key(healthy)
        val result = executor.evaluateListSnapshot(snapshot(damaged, healthy), false, 2)
        assertTrue(result.incompleteUnreadEvidenceBlocked)
        assertTrue(result.incompleteUnreadAllowsIndependentTraversal)
        assertEquals(healthy, result.nextCandidate)
        assertTrue(executor.attemptedSessionKeys.isEmpty())
        assertTrue(executor.ambiguousSessionIdentityKeys.isEmpty())

        val restored = PrivateMessagesTraversalTaskExecutor().apply { restore(executor.checkpoint()) }
        assertTrue(restored.observeIncompleteUnreadEvidence(snapshot(healthy)))
        assertTrue(restored.canContinueWithIncompleteUnread(snapshot(healthy)))
        assertTrue(runCatching { restored.renewExhaustedPrivateSelection() }.isFailure)

        val repaired = candidate(0, "Incomplete A", ChatUnreadStatus.UNREAD)
        assertFalse(restored.observeIncompleteUnreadEvidence(snapshot(repaired, healthy)))
        assertTrue(key(repaired) in restored.lockedUnreadSessionKeys)
        assertEquals(repaired, restored.selectNextCandidate(listOf(repaired), restored.lockedUnreadSessionKeys))
    }

    @Test
    fun p2OriginalIncompleteFaultRequiresItsOwnEvidenceWithoutMutatingCheckpoint() {
        val executor = PrivateMessagesTraversalTaskExecutor()
        val damaged = candidate(0, "Incomplete A", ChatUnreadStatus.UNREAD, previewBoundsValid = false)
        val healthy = candidate(1, "Healthy B", ChatUnreadStatus.READ)
        assertTrue(executor.observeIncompleteUnreadEvidence(snapshot(damaged)))
        val checkpoint = executor.checkpoint()
        fun assess(vararg rows: ChatListCandidateSnapshot) = assessPrivateListRecoveryFault(
            checkpoint, "PRIVATE_INCOMPLETE_UNREAD_ROW", snapshot(*rows)
        )
        assertEquals(PrivateListRecoveryFaultEvidence.ORIGINAL_INCOMPLETE_STILL_BLOCKED, assess(damaged))
        assertEquals(PrivateListRecoveryFaultEvidence.LOCAL_REMEDIATION, assess(damaged, healthy))
        assertEquals(PrivateListRecoveryFaultEvidence.LOCAL_REMEDIATION, assess(healthy))
        assertEquals(PrivateListRecoveryFaultEvidence.CLEARED,
            assess(candidate(0, "Incomplete A", ChatUnreadStatus.UNREAD)))
        assertEquals(checkpoint.unresolvedIncompleteUnreadKeys, executor.unresolvedIncompleteUnreadKeys)
        assertEquals(PrivateListRecoveryFaultEvidence.ORIGINAL_EVIDENCE_MISSING,
            assessPrivateListRecoveryFault(checkpoint.copy(unresolvedIncompleteUnreadKeys = emptySet()),
                "PRIVATE_INCOMPLETE_UNREAD_ROW", snapshot(healthy)))
    }

    @Test
    fun p2OriginalUnknownCannotBeClearedByDifferentCleanViewport() {
        val executor = PrivateMessagesTraversalTaskExecutor()
        val unknown = candidate(0, "Unknown A", ChatUnreadStatus.UNKNOWN)
        assertTrue(executor.observeUnreadBlockers(snapshot(unknown)))
        val checkpoint = executor.checkpoint()
        fun assess(vararg rows: ChatListCandidateSnapshot) = assessPrivateListRecoveryFault(
            checkpoint, "INITIAL_UNREAD_STATE_UNKNOWN", snapshot(*rows)
        )
        assertEquals(PrivateListRecoveryFaultEvidence.ORIGINAL_UNKNOWN_STILL_BLOCKED, assess(unknown))
        assertEquals(PrivateListRecoveryFaultEvidence.ORIGINAL_UNKNOWN_STILL_BLOCKED,
            assess(candidate(1, "Different B", ChatUnreadStatus.READ)))
        assertEquals(PrivateListRecoveryFaultEvidence.CLEARED,
            assess(candidate(0, "Unknown A", ChatUnreadStatus.READ)))
        assertEquals(PrivateListRecoveryFaultEvidence.LIST_STRUCTURE_INCOMPLETE,
            assessPrivateListRecoveryFault(checkpoint, "SERVICE_RECONNECT_CHECKPOINT",
                snapshot(candidate(0, "Unknown A", ChatUnreadStatus.READ)).copy(chatListExtractionTruncated = true)))
        assertTrue(executor.normalInboxUnreadStateUnknown)
        assertEquals(checkpoint.unresolvedUnknownUnreadKeys, executor.unresolvedUnknownUnreadKeys)
    }

    @Test
    fun p1RelocationPreservesRoundAndStopsAtRediscoveredPendingTarget() {
        val executor = PrivateMessagesTraversalTaskExecutor()
        val damaged = candidate(0, "Incomplete A", ChatUnreadStatus.UNREAD, previewBoundsValid = false)
        val healthy = candidate(1, "Healthy B", ChatUnreadStatus.READ)
        val page = snapshot(damaged, healthy).copy(windowGeneration = 1)
        executor.initialInboxPositionCheckCompleted = true
        executor.initialUnreadGateSwipeCompleted = true
        executor.phase = SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP
        executor.atTop = true
        executor.lockedUnreadSetFinalized = true
        executor.attemptedSessionKeys += key(healthy)
        executor.lockedUnreadSessionKeys += key(healthy)
        executor.ambiguousSessionIdentityKeys += key(candidate(2, "Collision", ChatUnreadStatus.READ))
        executor.prepareConfirmedSendReturnCheckpoint(runGeneration = executor.checkpointRunGeneration, sendConfirmationId = "confirmed-receipt", observedVisit = true, currentSessionKey = null)
        assertTrue(executor.observeIncompleteUnreadEvidence(page))
        val before = executor.checkpoint()
        assertFalse(executor.canBeginIncompleteUnreadRelocation(page.copy(chatListExtractionTruncated = true)))
        assertTrue(executor.beginIncompleteUnreadRelocation(page))
        val after = executor.checkpoint()
        assertEquals(before.attemptedSessionKeys, after.attemptedSessionKeys)
        assertEquals(before.lockedUnreadSessionKeys, after.lockedUnreadSessionKeys)
        assertEquals(before.ambiguousSessionIdentityKeys, after.ambiguousSessionIdentityKeys)
        assertEquals(before.unresolvedIncompleteUnreadKeys, after.unresolvedIncompleteUnreadKeys)
        assertEquals(before.lastSuccessfulTaskId, after.lastSuccessfulTaskId)
        assertTrue(after.lockedUnreadSetFinalized)
        assertTrue(after.fullListPollingRoundRequired)
        assertFalse(after.atTop)
        assertEquals(SessionListTraversalPhase.POSITIONING_AT_BOTTOM.name, after.phase)
        assertFalse(executor.beginIncompleteUnreadRelocation(page))

        val restored = PrivateMessagesTraversalTaskExecutor().apply { restore(after) }
        val repaired = candidate(0, "Incomplete A", ChatUnreadStatus.UNREAD)
        val repairedPage = snapshot(repaired, healthy).copy(windowGeneration = 1)
        assertFalse(restored.observeIncompleteUnreadEvidence(repairedPage))
        assertTrue(key(repaired) in restored.lockedUnreadSessionKeys)
        assertEquals(PrivateMessagesUnreadAdmissionDecision.UNREAD_BOUNDARY_CONFIRMED,
            restored.evaluateUnreadAdmission(repairedPage))
        assertFalse(restored.incompleteUnreadRelocationActive)
        assertEquals(SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP, restored.phase)
        assertEquals(repaired, restored.selectNextCandidate(repairedPage.chatListCandidates, restored.lockedUnreadSessionKeys))
        assertEquals(before.attemptedSessionKeys, restored.attemptedSessionKeys)
    }

    @Test
    fun p0IncompleteRowDoesNotAuthorizeUnsafeOrAnonymousViewport() {
        val named = candidate(0, "Incomplete A", ChatUnreadStatus.UNREAD, previewBoundsValid = false)
        val healthy = candidate(1, "Healthy B", ChatUnreadStatus.READ)
        val executor = PrivateMessagesTraversalTaskExecutor()
        assertTrue(executor.observeIncompleteUnreadEvidence(snapshot(named)))
        assertFalse(executor.canContinueWithIncompleteUnread(snapshot(named)))
        assertFalse(executor.canContinueWithIncompleteUnread(
            snapshot(named, healthy).copy(chatListExtractionTruncated = true)
        ))
        assertFalse(executor.canContinueWithIncompleteUnread(
            snapshot(named, candidate(1, "Healthy B", ChatUnreadStatus.UNKNOWN))
        ))
        val anonymous = candidate(0, "", ChatUnreadStatus.UNREAD)
        val anonymousExecutor = PrivateMessagesTraversalTaskExecutor()
        val result = anonymousExecutor.evaluateListSnapshot(snapshot(anonymous, healthy), false, 2)
        assertTrue(result.incompleteUnreadEvidenceBlocked)
        assertFalse(result.incompleteUnreadAllowsIndependentTraversal)
        assertEquals(null, result.nextCandidate)
    }

    @Test
    fun unnamedIncompleteRowResolvesOnlyWithMatchingFreshGeometryAndReadableEvidence() {
        val executor = PrivateMessagesTraversalTaskExecutor()
        val unknownName = candidate(0, "", ChatUnreadStatus.UNKNOWN)
        assertTrue(executor.observeIncompleteUnreadEvidence(snapshot(unknownName)))
        val savedHints = executor.unresolvedIncompleteUnreadKeys.toSet()
        assertEquals(1, savedHints.size)
        assertTrue(savedHints.single().startsWith("unnamed:"))
        val restored = PrivateMessagesTraversalTaskExecutor().apply { restore(executor.checkpoint()) }
        assertTrue(restored.observeIncompleteUnreadEvidence(snapshot(
            candidate(0, "Repaired name", ChatUnreadStatus.UNREAD, top = 500)
        )))
        assertEquals(savedHints, restored.unresolvedIncompleteUnreadKeys)
        assertFalse(restored.observeIncompleteUnreadEvidence(snapshot(
            candidate(0, "Repaired name", ChatUnreadStatus.UNREAD)
        )))
        assertTrue(restored.unresolvedIncompleteUnreadKeys.isEmpty())
    }

    @Test
    fun duplicateTitleWithOneIncompleteRowIsDurablyBlockedButOtherUnreadRemainsEligible() {
        val executor = PrivateMessagesTraversalTaskExecutor()
        val complete = candidate(0, "Shared Nickname", ChatUnreadStatus.UNREAD)
        val incomplete = candidate(1, "Shared Nickname", ChatUnreadStatus.UNREAD,
            previewBoundsValid = false)
        val unaffected = candidate(2, "Distinct Nickname", ChatUnreadStatus.UNREAD)
        val conflictingKey = key(complete)
        val result = executor.evaluateListSnapshot(snapshot(complete, incomplete, unaffected),
            wasWaitingForUnread = false, maxNoProgressScrolls = 2)
        assertTrue(result.incompleteUnreadEvidenceBlocked)
        assertTrue(result.newlyAmbiguousKeys.contains(conflictingKey))
        assertTrue(executor.ambiguousSessionIdentityKeys.contains(conflictingKey))
        assertEquals(unaffected, executor.selectNextCandidate(
            listOf(complete, incomplete, unaffected)
        ))

        val recovered = PrivateMessagesTraversalTaskExecutor().apply { restore(executor.checkpoint()) }
        assertTrue(recovered.ambiguousSessionIdentityKeys.contains(conflictingKey))
        assertTrue(recovered.unresolvedIncompleteUnreadKeys.isNotEmpty())
        val repaired = candidate(1, "Shared Nickname", ChatUnreadStatus.UNREAD,
            previewBoundsValid = true)
        assertFalse(recovered.observeIncompleteUnreadEvidence(snapshot(complete, repaired, unaffected)))
        // Identity collision stays isolated even after the transient geometry is repaired.
        assertEquals(unaffected, recovered.selectNextCandidate(
            listOf(complete, repaired, unaffected)
        ))
        recovered.renewExhaustedPrivateSelection()
        assertTrue(recovered.ambiguousSessionIdentityKeys.contains(conflictingKey))
    }

    @Test
    fun p8CombinedRecoveryMustResolveBothBlockersBeforeNextFullPollingRound() {
        val executor = PrivateMessagesTraversalTaskExecutor()
        val processedA = candidate(0, "Processed A", ChatUnreadStatus.READ)
        val unknownB = candidate(1, "Unknown B", ChatUnreadStatus.UNKNOWN)
        val incompleteC = candidate(2, "Incomplete C", ChatUnreadStatus.UNREAD,
            previewBoundsValid = false)
        val newD = candidate(3, "New D", ChatUnreadStatus.UNREAD)
        val blockedIdentity = key(candidate(4, "Identity collision", ChatUnreadStatus.UNREAD))

        executor.renewExhaustedPrivateSelection()
        executor.initialUnreadGateSwipeCompleted = true
        executor.phase = SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP
        executor.lockedUnreadSetFinalized = true
        executor.prepareConfirmedSendReturnCheckpoint(runGeneration = 17L, sendConfirmationId = null, observedVisit = true, currentSessionKey = null)
        executor.prepareConfirmedSendReturnCheckpoint(runGeneration = executor.checkpointRunGeneration, sendConfirmationId = "confirmed-prior-send", observedVisit = true, currentSessionKey = null)
        executor.attemptedSessionKeys += key(processedA)
        executor.lockedUnreadSessionKeys += key(processedA)
        executor.ambiguousSessionIdentityKeys += blockedIdentity
        assertTrue(executor.observeUnreadBlockers(snapshot(unknownB)))
        assertTrue(executor.observeIncompleteUnreadEvidence(snapshot(incompleteC)))

        // Simulate a service/process restart by discarding all in-memory executors.
        val saved = executor.checkpoint()
        val restored = PrivateMessagesTraversalTaskExecutor().apply { restore(saved) }
        assertFalse(restored.incompleteUnreadRelocationActive)
        assertEquals(saved.unresolvedUnknownUnreadKeys, restored.unresolvedUnknownUnreadKeys)
        assertEquals(saved.unresolvedIncompleteUnreadKeys, restored.unresolvedIncompleteUnreadKeys)
        assertEquals(saved.attemptedSessionKeys, restored.attemptedSessionKeys)
        assertEquals(saved.lockedUnreadSessionKeys, restored.lockedUnreadSessionKeys)
        assertEquals("confirmed-prior-send", restored.checkpointLastSuccessfulTaskId)
        assertTrue(restored.ambiguousSessionIdentityKeys.contains(blockedIdentity))

        // A different clean viewport cannot release either saved blocker.
        assertTrue(restored.observeUnreadBlockers(snapshot(
            candidate(5, "Different read row", ChatUnreadStatus.READ)
        )))
        assertTrue(restored.observeIncompleteUnreadEvidence(snapshot(
            candidate(5, "Different read row", ChatUnreadStatus.READ)
        )))
        assertTrue(runCatching { restored.renewExhaustedPrivateSelection() }.isFailure)
        assertEquals(setOf(key(processedA)), restored.attemptedSessionKeys)

        // The original UNKNOWN viewport and incomplete row each need new explicit proof.
        assertFalse(restored.observeUnreadBlockers(snapshot(
            candidate(1, "Unknown B", ChatUnreadStatus.READ)
        )))
        assertTrue(restored.observeIncompleteUnreadEvidence(snapshot(
            candidate(5, "Different read row", ChatUnreadStatus.READ)
        )))
        assertTrue(runCatching { restored.renewExhaustedPrivateSelection() }.isFailure)
        assertFalse(restored.observeIncompleteUnreadEvidence(snapshot(
            candidate(2, "Incomplete C", ChatUnreadStatus.UNREAD, previewBoundsValid = true)
        )))

        // Only now may a new round retire old A's selection cursor, not its send receipt
        // or the run-scoped identity conflict.
        restored.renewExhaustedPrivateSelection()
        assertTrue(restored.attemptedSessionKeys.isEmpty())
        assertTrue(restored.lockedUnreadSessionKeys.isEmpty())
        assertFalse(restored.incompleteUnreadRelocationActive)
        assertTrue(restored.ambiguousSessionIdentityKeys.contains(blockedIdentity))
        assertEquals("confirmed-prior-send", restored.checkpointLastSuccessfulTaskId)
        assertEquals(17L, restored.checkpointRunGeneration)
        assertEquals(null, restored.checkpointNextCursorKey)
        assertEquals(PrivateMessagesUnreadAdmissionDecision.CONTINUE_BOTTOM_POSITIONING,
            restored.evaluateUnreadAdmission(snapshot(newD)))
        assertEquals(setOf(key(newD)), restored.lockedUnreadSessionKeys)
        assertTrue(restored.initialUnreadGateSwipeCompleted)
        assertEquals(PrivateMessagesUnreadAdmissionDecision.CONTINUE_BOTTOM_POSITIONING,
            restored.evaluateUnreadAdmission(snapshot(newD)))
        assertEquals(setOf(key(newD)), restored.lockedUnreadSessionKeys)
        restored.phase = SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP
        restored.lockedUnreadSetFinalized = true
        assertEquals(newD, restored.evaluateListSnapshot(snapshot(newD), false, 2).nextCandidate)
    }

    @Test
    fun p8RestoredReanchorKeepsConfirmedAttemptAndNeverReusesOldSessionNode() {
        val original = candidate(0, "Sent session", ChatUnreadStatus.UNREAD, top = 100)
        val moved = candidate(3, "Sent session", ChatUnreadStatus.UNREAD, top = 900)
        val executor = PrivateMessagesTraversalTaskExecutor()
        executor.phase = SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP
        executor.lockedUnreadSetFinalized = true
        executor.attemptedSessionKeys += key(original)
        executor.lockedUnreadSessionKeys += key(original)
        executor.prepareConfirmedSendReturnCheckpoint(runGeneration = executor.checkpointRunGeneration, sendConfirmationId = "confirmed-send-unchanged", observedVisit = true, currentSessionKey = null)
        executor.rememberRecoveryAnchor(original)
        executor.lastStableSessionListVisibleKeys = executor.visibleSessionKeys(snapshot(original))
        executor.beginSession(original, key(original), "obsolete-window")
        executor.pendingScrollBaseline = executor.visibleSessionKeys(snapshot(original))

        val restored = PrivateMessagesTraversalTaskExecutor().apply { restore(executor.checkpoint()) }
        assertEquals(null, restored.currentSessionCandidate)
        assertEquals(null, restored.currentSessionKey)
        assertEquals(null, restored.pendingScrollBaseline)
        assertFalse(restored.isRestoredViewportCompatible(snapshot(moved)))
        assertEquals(
            PrivateMessagesTraversalTaskExecutor.RestoreReanchorStatus.REANCHORED,
            restored.reanchorRestoredCheckpoint(snapshot(moved)).status
        )
        assertEquals(setOf(key(original)), restored.attemptedSessionKeys)
        assertEquals(setOf(key(original)), restored.lockedUnreadSessionKeys)
        assertEquals("confirmed-send-unchanged", restored.checkpointLastSuccessfulTaskId)
        assertEquals(null, restored.selectNextCandidate(
            snapshot(moved).chatListCandidates, restored.lockedUnreadSessionKeys
        ))
    }

    @Test
    fun restoredViewportMismatchReanchorsBySessionNameWithoutReusingCoordinates() {
        val executor = PrivateMessagesTraversalTaskExecutor()
        val saved = candidate(0, "Alice", ChatUnreadStatus.UNREAD, top = 400)
        val neighbor = candidate(1, "Other", ChatUnreadStatus.READ, top = 100)
        executor.lastStableSessionListVisibleKeys = executor.visibleSessionKeys(snapshot(saved, neighbor))
        executor.rememberRecoveryAnchor(saved)

        val moved = candidate(4, "Alice", ChatUnreadStatus.UNREAD, top = 900)
        val current = snapshot(candidate(1, "Other", ChatUnreadStatus.READ), moved)
        assertFalse(executor.isRestoredViewportCompatible(current))
        assertTrue("Fresh neighboring identity proves continuity", executor.hasRestoredViewportContinuity(current))

        val result = executor.reanchorRestoredCheckpoint(current)

        assertEquals(
            PrivateMessagesTraversalTaskExecutor.RestoreReanchorStatus.REANCHORED,
            result.status
        )
        assertEquals(moved, result.matchedCandidate)
        assertEquals(executor.visibleSessionKeys(current), executor.lastStableSessionListVisibleKeys)
        assertEquals("Alice", executor.resumeSessionName)
    }

    @Test
    fun restoredViewportMismatchWithoutAnchorPreservesOriginalViewport() {
        val executor = PrivateMessagesTraversalTaskExecutor()
        executor.lastStableSessionListVisibleKeys = listOf("old@0,100,720,240")

        val current = snapshot(candidate(2, "New row", ChatUnreadStatus.UNREAD, top = 500))
        val result = executor.reanchorRestoredCheckpoint(current)

        assertEquals(
            PrivateMessagesTraversalTaskExecutor.RestoreReanchorStatus.NOT_FOUND,
            result.status
        )
        assertEquals(listOf("old@0,100,720,240"), executor.lastStableSessionListVisibleKeys)
    }

    @Test
    fun disconnectedReturnCannotSelectOrReplaceOriginalScanAndSafeRescanSurvivesRestore() {
        val executor = executorForPositionedLockedUnreadScan()
        val done = candidate(0, "Done", ChatUnreadStatus.READ)
        val pending = candidate(1, "Pending", ChatUnreadStatus.UNREAD)
        val unseen = candidate(2, "Previously unseen", ChatUnreadStatus.UNREAD)
        val original = snapshot(done, pending)
        executor.recordVerifiedViewport(original)
        executor.rememberRecoveryAnchor(done)
        executor.attemptedSessionKeys += key(done)
        executor.lockedUnreadSessionKeys += setOf(key(done), key(pending))
        executor.prepareConfirmedSendReturnCheckpoint(runGeneration = executor.checkpointRunGeneration, sendConfirmationId = "confirmed-send", observedVisit = true, currentSessionKey = null)
        val oldKeys = executor.lastStableSessionListVisibleKeys
        val jumped = snapshot(unseen)
        val invalid = executor.evaluateListSnapshot(jumped, false, 2, allowExpectedSessionReturnViewportChange = true)
        assertTrue(invalid.viewportPositionInvalidated)
        assertEquals(null, invalid.nextCandidate)
        assertEquals(oldKeys, executor.lastStableSessionListVisibleKeys)
        executor.beginScanContinuityRecovery()
        val restored = PrivateMessagesTraversalTaskExecutor().apply { restore(executor.checkpoint()) }
        assertTrue(restored.scanContinuityRecoveryPending)
        assertEquals(oldKeys, restored.lastStableSessionListVisibleKeys)
        assertEquals(setOf(key(done)), restored.attemptedSessionKeys)
        assertEquals("confirmed-send", restored.checkpointLastSuccessfulTaskId)
        val duringPositioning = restored.evaluateListSnapshot(snapshot(pending, unseen), false, 2)
        assertEquals(PrivateMessagesUnreadAdmissionDecision.CONTINUE_BOTTOM_POSITIONING, duringPositioning.unreadAdmissionDecision)
        assertEquals(null, duringPositioning.nextCandidate)
        assertEquals(oldKeys, restored.lastStableSessionListVisibleKeys)
        assertTrue(runCatching { restored.renewExhaustedPrivateSelection() }.isFailure)
        restored.confirmPhysicalEndForReturnTraversal()
        restored.recordVerifiedViewport(snapshot(pending, unseen))
        assertFalse(restored.scanContinuityRecoveryPending)
        val resumed = restored.evaluateListSnapshot(snapshot(pending, unseen), false, 2)
        assertEquals(unseen, resumed.nextCandidate)
        assertEquals(setOf(key(done)), restored.attemptedSessionKeys)
        assertTrue(restored.pendingKnownUnreadKeys().contains(key(pending)))
    }

    @Test
    fun l07dRestoredRescanStopsAtFreshReadBoundaryWithoutRetiringMissingWork() {
        val executor = executorForPositionedLockedUnreadScan()
        val processed = candidate(0, "Processed", ChatUnreadStatus.READ)
        val nowReadBefore = candidate(1, "Now read", ChatUnreadStatus.UNREAD)
        val missing = candidate(2, "Offscreen pending", ChatUnreadStatus.UNREAD)
        val damaged = candidate(3, "Incomplete", ChatUnreadStatus.UNREAD, previewBoundsValid = false)
        executor.attemptedSessionKeys += key(processed)
        executor.lockedUnreadSessionKeys += setOf(key(processed), key(nowReadBefore), key(missing))
        executor.recordVerifiedViewport(snapshot(processed, nowReadBefore))
        executor.prepareConfirmedSendReturnCheckpoint(runGeneration = executor.checkpointRunGeneration, sendConfirmationId = "receipt", observedVisit = true, currentSessionKey = null)
        executor.prepareConfirmedSendReturnCheckpoint(runGeneration = executor.checkpointRunGeneration, sendConfirmationId = executor.checkpointLastSuccessfulTaskId, observedVisit = false, currentSessionKey = key(missing))
        executor.observeIncompleteUnreadEvidence(snapshot(damaged))
        executor.beginScanContinuityRecovery()
        val saved = executor.checkpoint()
        val restored = PrivateMessagesTraversalTaskExecutor().apply { restore(saved) }
        val read = snapshot(candidate(1, "Now read", ChatUnreadStatus.READ),
            candidate(4, "System", ChatUnreadStatus.UNREAD, selectionClass = "SYSTEM_ENTRY"))
        assertEquals(PrivateMessagesUnreadAdmissionDecision.WAIT_FOR_UNREAD_BOUNDARY_CONFIRMATION,
            restored.evaluateListSnapshot(read, false, 2).unreadAdmissionDecision)
        assertTrue(restored.scanContinuityRecoveryPending)
        assertEquals(saved.lastStableVisibleKeys, restored.lastStableSessionListVisibleKeys)
        // Neither an interrupted observation nor a truncated snapshot can finish recovery.
        restored.clearRecoveryViewportEvidence()
        assertEquals(PrivateMessagesUnreadAdmissionDecision.WAIT_FOR_UNREAD_BOUNDARY_CONFIRMATION,
            restored.evaluateListSnapshot(read, false, 2).unreadAdmissionDecision)
        assertEquals(PrivateMessagesUnreadAdmissionDecision.CONTINUE_BOTTOM_POSITIONING,
            restored.evaluateListSnapshot(read.copy(chatListExtractionTruncated = true), false, 2).unreadAdmissionDecision)
        assertTrue(restored.scanContinuityRecoveryPending)
        assertEquals(PrivateMessagesUnreadAdmissionDecision.WAIT_FOR_UNREAD_BOUNDARY_CONFIRMATION,
            restored.evaluateListSnapshot(read, false, 2).unreadAdmissionDecision)
        val confirmed = restored.evaluateListSnapshot(read, false, 2)
        assertEquals(PrivateMessagesUnreadAdmissionDecision.UNREAD_BOUNDARY_CONFIRMED, confirmed.unreadAdmissionDecision)
        assertFalse(restored.scanContinuityRecoveryPending)
        assertEquals(SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP, restored.phase)
        assertEquals(restored.visibleSessionKeys(read), restored.lastStableSessionListVisibleKeys)
        assertEquals(saved.attemptedSessionKeys, restored.attemptedSessionKeys)
        assertEquals(setOf(key(missing)), restored.pendingKnownUnreadKeys())
        assertFalse(key(nowReadBefore) in restored.lockedUnreadSessionKeys)
        assertEquals(saved.unresolvedIncompleteUnreadKeys, restored.unresolvedIncompleteUnreadKeys)
        assertEquals(saved.lastSuccessfulTaskId, restored.checkpointLastSuccessfulTaskId)
        assertEquals(saved.nextCursorKey, restored.checkpointNextCursorKey)
        assertEquals(null, confirmed.nextCandidate)
        val secondRestore = PrivateMessagesTraversalTaskExecutor().apply { restore(restored.checkpoint()) }
        assertFalse(secondRestore.scanContinuityRecoveryPending)
        assertEquals(SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP, secondRestore.phase)
    }

    @Test
    fun l07dNamedRelocationUsesReadBoundaryButKeepsUnresolvedWork() {
        val executor = PrivateMessagesTraversalTaskExecutor().apply {
            initialInboxPositionCheckCompleted = true
            initialUnreadGateSwipeCompleted = true
            lockedUnreadSetFinalized = true
            phase = SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP
            atTop = true
        }
        val damaged = candidate(0, "Incomplete", ChatUnreadStatus.UNREAD, previewBoundsValid = false)
        val healthy = candidate(1, "Healthy", ChatUnreadStatus.READ)
        val mixed = snapshot(damaged, healthy)
        assertTrue(executor.observeIncompleteUnreadEvidence(mixed))
        assertTrue(executor.beginIncompleteUnreadRelocation(mixed))
        val saved = executor.checkpoint()
        val restored = PrivateMessagesTraversalTaskExecutor().apply { restore(saved) }
        val read = snapshot(healthy)
        assertEquals(PrivateMessagesUnreadAdmissionDecision.WAIT_FOR_UNREAD_BOUNDARY_CONFIRMATION,
            restored.evaluateListSnapshot(read, false, 2).unreadAdmissionDecision)
        assertTrue(restored.incompleteUnreadRelocationActive)
        assertEquals(PrivateMessagesUnreadAdmissionDecision.UNREAD_BOUNDARY_CONFIRMED,
            restored.evaluateListSnapshot(read, false, 2).unreadAdmissionDecision)
        assertFalse(restored.incompleteUnreadRelocationActive)
        assertEquals(saved.unresolvedIncompleteUnreadKeys, restored.unresolvedIncompleteUnreadKeys)
        assertEquals(SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP, restored.phase)
        assertTrue(runCatching { restored.renewExhaustedPrivateSelection() }.isFailure)
        restored.atTop = true
        assertTrue(restored.canBeginIncompleteUnreadRelocation(read))
    }

    @Test
    fun movedSingleRecoveryContactCannotProveContinuityOfDifferentViewport() {
        val executor = PrivateMessagesTraversalTaskExecutor()
        val moved = candidate(0, "Moved contact", ChatUnreadStatus.READ)
        val neighbor = candidate(1, "Original neighbor", ChatUnreadStatus.UNREAD)
        executor.recordVerifiedViewport(snapshot(moved, neighbor))
        executor.rememberRecoveryAnchor(moved)
        val oldKeys = executor.lastStableSessionListVisibleKeys
        val unrelated = candidate(2, "Unrelated", ChatUnreadStatus.READ)
        val fresh = snapshot(moved, unrelated)
        assertEquals(PrivateMessagesTraversalTaskExecutor.RestoreReanchorStatus.REANCHORED,
            executor.reanchorRestoredCheckpoint(fresh).status)
        assertFalse(executor.hasRestoredViewportContinuity(fresh))
        assertEquals(oldKeys, executor.lastStableSessionListVisibleKeys)
    }

    @Test
    fun verifiedInterruptedSessionSurvivesReadBadgeLossAndRestoreWithoutAdmittingOtherReadRows() {
        val executor = executorForPositionedLockedUnreadScan()
        val original = candidate(0, "Interrupted", ChatUnreadStatus.UNREAD)
        val read = candidate(0, "Interrupted", ChatUnreadStatus.READ)
        val other = candidate(1, "Other read", ChatUnreadStatus.READ)
        // The previous viewport must be verified before departure. R02 must not
        // treat an empty checkpoint viewport as proof of continuous traversal.
        executor.recordVerifiedViewport(snapshot(original, other))
        executor.beginSession(original, key(original), "original-window")
        executor.attemptedSessionKeys += key(original)
        val detail = snapshot(original).copy(
            pageKind = com.freedom.features.aireply.ports.ChatPageKind.CHAT_DETAIL_CANDIDATE,
            chatTitleText = "与Interrupted对话",
            inputFieldTarget = original.rowTarget,
            messageListTarget = original.rowTarget,
            windowGeneration = 1L
        )
        assertTrue(executor.recordVerifiedDetailEntry(detail, 100L))
        val restored = PrivateMessagesTraversalTaskExecutor().apply { restore(executor.checkpoint()) }
        assertEquals(setOf(key(original)), restored.pendingKnownUnreadKeys())
        val list = snapshot(read, other)
        assertTrue(restored.canRecoverInterruptedRow(list, read))
        assertFalse(restored.canRecoverInterruptedRow(list, other))
        assertFalse(restored.canRecoverInterruptedRow(snapshot(read, candidate(1, "Interrupted", ChatUnreadStatus.READ)), read))
        val unknown = candidate(0, "Interrupted", ChatUnreadStatus.UNKNOWN)
        assertFalse(restored.canRecoverInterruptedRow(snapshot(unknown), unknown))
        val decision = restored.evaluateListSnapshot(list, false, 2)
        assertFalse(decision.viewportPositionInvalidated)
        assertEquals(read, decision.nextCandidate)
        assertEquals(setOf(key(original)), restored.pendingKnownUnreadKeys())
        restored.beginSession(read, key(read), "new-window")
        assertTrue(restored.recoveringUnfinishedSession)
        assertFalse(restored.verifyUnfinishedIdentity(read))
        val verified = read.apply {
            contactIdentity = ContactRowIdentity("snapshot", "temp", "original-id", ContactIdentityConfidence.PLATFORM_ID_VERIFIED)
        }
        assertTrue(restored.verifyUnfinishedIdentity(verified))
        val wrong = candidate(0, "Interrupted", ChatUnreadStatus.READ).apply {
            contactIdentity = ContactRowIdentity("snapshot", "temp", "different-id", ContactIdentityConfidence.PLATFORM_ID_VERIFIED)
        }
        assertFalse(restored.verifyUnfinishedIdentity(wrong))
        assertEquals(key(verified), restored.currentUnfinishedSession()?.verifiedKey)
        assertTrue(restored.completeCurrentUnfinishedSession())
        assertTrue(restored.checkpoint().unfinishedSessions.isEmpty())
        assertTrue(restored.pendingKnownUnreadKeys().isEmpty())
        assertEquals(null, restored.selectNextCandidate(list.chatListCandidates))
    }

    @Test
    fun r03bDeferredSendPreservesOriginalVisitAndLetsSevenOtherUnreadRowsProceed() {
        val executor = executorForPositionedLockedUnreadScan()
        val original = candidate(7, "Deferred", ChatUnreadStatus.UNREAD)
        val others = (0..6).map { candidate(it, "Other $it", ChatUnreadStatus.UNREAD) }
        val inbox = snapshot(*(others + original).toTypedArray())
        executor.recordVerifiedViewport(inbox)
        executor.lockedUnreadSessionKeys += (others + original).map(::key)
        executor.beginSession(original, key(original), "original-window")
        executor.attemptedSessionKeys += key(original)
        val detail = snapshot(original).copy(
            pageKind = com.freedom.features.aireply.ports.ChatPageKind.CHAT_DETAIL_CANDIDATE,
            chatTitleText = "与Deferred对话",
            inputFieldTarget = original.rowTarget,
            messageListTarget = original.rowTarget,
            windowGeneration = 1L
        )
        assertTrue(executor.recordVerifiedDetailEntry(detail, 100L))
        val verified = candidate(7, "Deferred", ChatUnreadStatus.UNREAD).apply {
            contactIdentity = ContactRowIdentity("snapshot", "temp", "deferred-id", ContactIdentityConfidence.PLATFORM_ID_VERIFIED)
        }
        assertTrue(executor.verifyUnfinishedIdentity(verified))
        val originalVisit = executor.currentUnfinishedSession()!!
        assertTrue(executor.deferCurrentUnfinishedSend())
        assertEquals(originalVisit.copy(disposition = UnfinishedPrivateSessionDisposition.SEND_DEFERRED_THIS_ROUND),
            executor.currentUnfinishedSession())
        val restored = PrivateMessagesTraversalTaskExecutor().apply {
            restore(executor.checkpoint())
            resumeAfterReturnedInbox()
        }
        assertEquals(others.map(::key).toSet(), restored.pendingKnownUnreadKeys())
        assertTrue(restored.isDeferredForCurrentRound(key(verified)))
        assertTrue(restored.isDeferredForCurrentRound(key(original)))
        assertFalse(restored.canRecoverInterruptedRow(inbox, original))
        assertFalse(restored.hasUnparkedUnread(snapshot(original)))
        assertTrue(restored.hasUnparkedUnread(inbox))
        // The preferred retry, ordinary selection and freshly verified return
        // selection all reject the parked row even if it is still UNREAD.
        assertEquals(others.last(), restored.selectNextCandidate(inbox.chatListCandidates, preferredRetryKey = key(original)))
        assertEquals(others.last(), restored.nextFreshReturnCandidate(inbox, preferredRetryKey = key(original)))
        val processed = mutableSetOf<String>()
        repeat(7) {
            val next = restored.selectNextCandidate(inbox.chatListCandidates)!!
            assertTrue(processed.add(key(next)))
            restored.attemptedSessionKeys += key(next)
        }
        assertEquals(others.map(::key).toSet(), processed)
        assertEquals(null, restored.selectNextCandidate(inbox.chatListCandidates))
        assertTrue(restored.pendingKnownUnreadKeys().isEmpty())
        assertFalse(restored.hasPendingVisibleReturnWork(snapshot(original)))
        assertEquals(originalVisit.openedAtMillis, restored.checkpoint().unfinishedSessions.single().openedAtMillis)
        // The original obligation remains, without holding the completed scan.
        restored.renewExhaustedPrivateSelection()
        assertEquals(UnfinishedPrivateSessionDisposition.SEND_REVISIT_ELIGIBLE,
            restored.checkpoint().unfinishedSessions.single().disposition)
        assertFalse(restored.isDeferredForCurrentRound(key(original)))
        // PP includes a retained historical visit in outstanding work after a new pass.
        assertEquals(setOf(originalVisit.sourceKey), restored.pendingKnownUnreadKeys())
        val read = candidate(7, "Deferred", ChatUnreadStatus.READ)
        val unrelated = candidate(6, "Other read", ChatUnreadStatus.READ)
        val readList = snapshot(read, unrelated)
        assertTrue(restored.canRecoverInterruptedRow(readList, read))
        assertFalse(restored.canRecoverInterruptedRow(readList, unrelated))
        assertEquals(read, restored.selectNextCandidate(readList.chatListCandidates))
        assertEquals(null, restored.selectNextCandidate(listOf(unrelated)))
        restored.beginSession(read, key(read), "revisit-window")
        assertTrue(restored.recoveringUnfinishedSession)
        assertTrue(restored.recordVerifiedDetailEntry(detail, 200L))
        assertEquals(originalVisit.openedAtMillis, restored.currentUnfinishedSession()?.openedAtMillis)
        assertEquals(UnfinishedPrivateSessionDisposition.SEND_DEFERRED_THIS_ROUND,
            restored.currentUnfinishedSession()?.disposition)
        assertFalse(restored.verifyUnfinishedIdentity(read))
        assertTrue(restored.verifyUnfinishedIdentity(verified))
        val request = "a".repeat(64)
        assertTrue(restored.recordVerifiedVisitReplyRequestKey(request))
        val linked = requireNotNull(restored.currentUnfinishedSession())
        assertEquals(request, linked.replyRequestKey)
        // This component is called only after the runtime proves the original return.
        // A failed checkpoint save must leave the linked visit available for recovery.
        assertTrue(runCatching {
            restored.completeVerifiedReturn(linked) { error("injected return checkpoint failure") }
        }.isFailure)
        assertEquals(listOf(linked), restored.checkpoint().unfinishedSessions)
        assertTrue(restored.completeVerifiedReturn(linked) { projected ->
            assertTrue(projected.unfinishedSessions.isEmpty())
            assertTrue(linked.sourceKey in projected.attemptedSessionKeys)
        })
        assertTrue(restored.checkpoint().unfinishedSessions.isEmpty())
    }

    @Test
    fun rejectedPreparedVisitParkingIsDurableAndDoesNotDiscardHistoryOrBlockOtherUnread() {
        val executor = executorForPositionedLockedUnreadScan()
        val rejected = candidate(1, "Rejected", ChatUnreadStatus.UNREAD)
        val other = candidate(0, "Other", ChatUnreadStatus.UNREAD)
        val inbox = snapshot(other, rejected)
        executor.recordVerifiedViewport(inbox)
        executor.lockedUnreadSessionKeys += listOf(key(other), key(rejected))
        val prepared = requireNotNull(executor.prepareSessionTapMemory(rejected, 100L) {
            assertEquals(1, it.unfinishedSessions.size)
        }).first
        executor.beginSession(rejected, key(rejected), "original-window", prepared)
        executor.attemptedSessionKeys += key(rejected)
        assertEquals(prepared, executor.currentUnfinishedSession())
        assertTrue(prepared.awaitingDetailVerification)
        assertTrue(runCatching {
            executor.deferRejectedCurrentVisit { error("injected checkpoint failure") }
        }.isFailure)
        assertEquals(listOf(prepared), executor.checkpoint().unfinishedSessions)
        val parked = prepared.copy(disposition = UnfinishedPrivateSessionDisposition.SEND_DEFERRED_THIS_ROUND)
        assertTrue(executor.deferRejectedCurrentVisit { projected ->
            assertEquals(listOf(parked), projected.unfinishedSessions)
            assertNull(projected.lastSuccessfulTaskId)
        })
        assertEquals(listOf(parked), executor.checkpoint().unfinishedSessions)
        executor.clearCurrentSession()
        assertEquals(other, executor.selectNextCandidate(inbox.chatListCandidates, preferredRetryKey = key(rejected)))
        executor.attemptedSessionKeys += key(other)
        assertNull(executor.selectNextCandidate(inbox.chatListCandidates))
        executor.renewExhaustedPrivateSelection()
        assertEquals(listOf(parked.copy(disposition = UnfinishedPrivateSessionDisposition.SEND_REVISIT_ELIGIBLE)),
            executor.checkpoint().unfinishedSessions)
        assertFalse(executor.isDeferredForCurrentRound(key(rejected)))
        assertTrue(executor.canRecoverInterruptedRow(inbox, rejected))
    }

    @Test
    fun l08cUnreadableVisitUsesExistingRoundParkingButCannotParkLinkedReply() {
        val row = candidate(0, "Visual", ChatUnreadStatus.UNREAD)
        val executor = PrivateMessagesTraversalTaskExecutor()
        executor.beginSession(row, key(row), "window")
        val detail = snapshot(row).copy(
            pageKind = com.freedom.features.aireply.ports.ChatPageKind.CHAT_DETAIL_CANDIDATE,
            chatTitleText = "与Visual对话",
            inputFieldTarget = row.rowTarget, messageListTarget = row.rowTarget, windowGeneration = 1L)
        assertTrue(executor.recordVerifiedDetailEntry(detail, 100L))
        val verified = candidate(0, "Visual", ChatUnreadStatus.UNREAD).apply {
            contactIdentity = ContactRowIdentity("snapshot", "temp", "visual-id", ContactIdentityConfidence.PLATFORM_ID_VERIFIED)
        }
        assertTrue(executor.verifyUnfinishedIdentity(verified))
        assertTrue(executor.deferCurrentUnfinishedRead())
        val parked = executor.checkpoint()
        assertEquals(UnfinishedPrivateSessionDisposition.SEND_DEFERRED_THIS_ROUND,
            parked.unfinishedSessions.single().disposition)
        assertNull(parked.unfinishedSessions.single().replyRequestKey)
        assertNull(parked.lastSuccessfulTaskId)
        val restored = PrivateMessagesTraversalTaskExecutor().apply {
            restore(parked)
            resumeAfterReturnedInbox()
        }
        assertTrue(restored.isDeferredForCurrentRound(key(row)))
        assertFalse(restored.canRecoverInterruptedRow(snapshot(row), row))
        assertTrue(executor.recordVerifiedVisitReplyRequestKey("a".repeat(64)))
        assertFalse(executor.deferCurrentUnfinishedRead())
    }

    @Test
    fun r03bDeferralNeverClearsIndependentUnreadUnknownOrIncompleteEvidence() {
        val executor = executorForPositionedLockedUnreadScan()
        val row = candidate(0, "Deferred", ChatUnreadStatus.UNREAD)
        executor.beginSession(row, key(row), "original-window")
        assertTrue(executor.recordVerifiedDetailEntry(snapshot(row).copy(
            pageKind = com.freedom.features.aireply.ports.ChatPageKind.CHAT_DETAIL_CANDIDATE,
            chatTitleText = "与Deferred对话",
            inputFieldTarget = row.rowTarget,
            messageListTarget = row.rowTarget,
            windowGeneration = 1L
        ), 100L))
        assertTrue(executor.deferCurrentUnfinishedSend())
        executor.clearCurrentSession()
        val unknown = candidate(0, "Deferred", ChatUnreadStatus.UNKNOWN, badgePresent = true)
        val fresh = snapshot(unknown)
        assertTrue(executor.hasPendingVisibleReturnWork(fresh))
        assertFalse(executor.canRecoverInterruptedRow(fresh, unknown))
        assertTrue(executor.observeUnreadBlockers(fresh))
        assertTrue(runCatching { executor.renewExhaustedPrivateSelection() }.isFailure)
        assertEquals(UnfinishedPrivateSessionDisposition.SEND_DEFERRED_THIS_ROUND,
            executor.checkpoint().unfinishedSessions.single().disposition)
    }

    private fun key(candidate: ChatListCandidateSnapshot): String =
        com.freedom.features.aireply.ports.ChatSessionManagementPolicy.stableSessionKey(candidate)

    @Test
    fun collectionEvidenceProposesTopOnlyDuringReturnScanWithoutAProbeScroll() {
        val executor = PrivateMessagesTraversalTaskExecutor()
        val row = candidate(3, "Unread", ChatUnreadStatus.UNREAD)
        val top = snapshot(row).copy(
            windowGeneration = 1L,
            chatListCollectionRowCount = 67,
            chatListVisibleCollectionRows = (0..7).toList(),
            chatListCanScrollForward = true,
            chatListCanScrollBackward = false
        )
        assertEquals(true, executor.collectionBoundaryEvidence(top, toTop = true))
        val startup = executor.evaluateListSnapshot(top, false, 2)
        assertEquals(PrivateMessagesScrollObservationDecision.NO_PENDING_SCROLL, startup.scrollDecision)
        assertEquals(PrivateMessagesUnreadAdmissionDecision.CONTINUE_BOTTOM_POSITIONING, startup.unreadAdmissionDecision)
        executor.phase = SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP
        executor.lockedUnreadSetFinalized = true
        assertEquals(
            PrivateMessagesScrollObservationDecision.TOP_BOUNDARY_CANDIDATE,
            executor.evaluateListSnapshot(top, false, 2).scrollDecision
        )
        assertEquals(null, executor.pendingScrollBaseline)
        assertEquals(PrivateMessagesScrollObservationDecision.NO_PENDING_SCROLL,
            executor.evaluateListSnapshot(top, false, 2, allowCollectionTopConfirmation = false).scrollDecision)
        assertEquals(false, executor.collectionBoundaryEvidence(top.copy(chatListCanScrollBackward = true), toTop = true))
        assertEquals(false, executor.collectionBoundaryEvidence(top.copy(
            chatListVisibleCollectionRows = (5..14).toList(),
            chatListCanScrollBackward = true
        ), toTop = true))
        assertEquals(null, executor.collectionBoundaryEvidence(top.copy(
            chatListVisibleCollectionRows = listOf(0, 0, 1)
        ), toTop = true))
        assertEquals(null, executor.collectionBoundaryEvidence(top.copy(
            chatListCanScrollBackward = null
        ), toTop = true))
        assertEquals(null, executor.collectionBoundaryEvidence(top.copy(
            chatListExtractionTruncated = true
        ), toTop = true))
        assertFalse(executor.boundaryConfirmationKeys(top) ==
            executor.boundaryConfirmationKeys(top.copy(chatListVisibleCollectionRows = emptyList())))
    }

    @Test
    fun collectionRangeMeasuresScrollWithoutExactCoordinateEquality() {
        val executor = PrivateMessagesTraversalTaskExecutor()
        val first = snapshot(candidate(0, "Same", ChatUnreadStatus.UNREAD, top = 100)).copy(
            windowGeneration = 1L,
            chatListCollectionRowCount = 67,
            chatListVisibleCollectionRows = (5..14).toList(),
            chatListCanScrollForward = true,
            chatListCanScrollBackward = true
        )
        val jitter = first.copy(chatListCandidates = listOf(
            candidate(1, "Same", ChatUnreadStatus.UNREAD, top = 105)
        ))
        assertFalse(executor.visibleSessionKeys(first) == executor.visibleSessionKeys(jitter))
        executor.pendingScrollBaseline = executor.scrollPositionKeys(first)
        assertEquals(
            PrivateMessagesScrollObservationDecision.BOTTOM_NO_PROGRESS,
            executor.consumePendingScrollObservation(executor.scrollPositionKeys(jitter), 2, false)
        )
        executor.pendingScrollBaseline = executor.scrollPositionKeys(jitter)
        val moved = jitter.copy(
            chatListVisibleCollectionRows = (13..22).toList(),
            chatListCandidates = listOf(candidate(2, "Newly exposed", ChatUnreadStatus.UNREAD))
        )
        assertEquals(
            PrivateMessagesScrollObservationDecision.BOTTOM_VIEWPORT_CHANGED,
            executor.consumePendingScrollObservation(executor.scrollPositionKeys(moved), 2, false)
        )
        executor.pendingScrollBaseline = executor.scrollPositionKeys(first)
        executor.pendingScrollToTop = true
        assertEquals(
            PrivateMessagesScrollObservationDecision.TOP_VIEWPORT_CHANGED,
            executor.consumePendingScrollObservation(
                executor.scrollPositionKeys(jitter.copy(chatListVisibleCollectionRows = emptyList())), 2
            )
        )
        executor.pendingScrollBaseline = executor.scrollPositionKeys(first)
        executor.pendingScrollToTop = true
        assertEquals(
            PrivateMessagesScrollObservationDecision.TOP_NO_PROGRESS_RETRY,
            executor.consumePendingScrollObservation(executor.scrollPositionKeys(first), 1, false)
        )
    }

    @Test
    fun readViewportExcludesClippedRowsButDoesNotTreatTheirUnknownAsRead() {
        val executor = PrivateMessagesTraversalTaskExecutor()
        val read = candidate(0, "Complete read", ChatUnreadStatus.READ)
        // Android clamps this short visible rectangle to the viewport; the adapter
        // reports separate layout-height evidence that the holder is clipped.
        val clipped = candidate(1, "Clipped edge", ChatUnreadStatus.UNKNOWN,
            top = 1530, rowHeight = 70, clippedAtEdge = true)
        val systemUnread = candidate(2, "System entry", ChatUnreadStatus.UNREAD,
            top = 400, selectionClass = "SYSTEM_ENTRY")
        val page = snapshot(read, clipped, systemUnread)
        assertEquals(PrivateMessagesUnreadAdmissionDecision.WAIT_FOR_UNREAD_BOUNDARY_CONFIRMATION,
            executor.evaluateListSnapshot(page, false, 2).unreadAdmissionDecision)
        assertEquals(PrivateMessagesUnreadAdmissionDecision.UNREAD_BOUNDARY_CONFIRMED,
            executor.evaluateListSnapshot(page, false, 2).unreadAdmissionDecision)
        assertEquals(ChatUnreadStatus.UNKNOWN, clipped.unreadStatus)
        assertTrue(executor.unresolvedIncompleteUnreadKeys.isEmpty())
        assertTrue(executor.lockedUnreadSessionKeys.isEmpty())
    }

    @Test
    fun l07cSystemBadgesAreReadForBoundaryWithoutChangingRawStateOrEligibility() {
        val executor = PrivateMessagesTraversalTaskExecutor()
        val read = candidate(0, "Read private", ChatUnreadStatus.READ)
        val systemUnread = candidate(1, "System", ChatUnreadStatus.UNREAD, selectionClass = "SYSTEM_ENTRY")
        val systemUnknown = candidate(1, "System", ChatUnreadStatus.UNKNOWN, selectionClass = "SYSTEM_ENTRY")
        val policy = com.freedom.features.aireply.ports.ChatSessionManagementPolicy
        assertEquals(ChatUnreadStatus.READ, policy.privateBoundaryReadStatus(systemUnread))
        assertEquals(ChatUnreadStatus.READ, policy.privateBoundaryReadStatus(systemUnknown))
        assertFalse(policy.isEligible(systemUnread))
        assertFalse(policy.isEligible(systemUnknown))
        assertEquals(PrivateMessagesUnreadAdmissionDecision.WAIT_FOR_UNREAD_BOUNDARY_CONFIRMATION,
            executor.evaluateUnreadAdmission(snapshot(read, systemUnread)))
        assertEquals(PrivateMessagesUnreadAdmissionDecision.UNREAD_BOUNDARY_CONFIRMED,
            executor.evaluateUnreadAdmission(snapshot(read, systemUnknown)))
        assertEquals(ChatUnreadStatus.UNREAD, systemUnread.unreadStatus)
        assertEquals(ChatUnreadStatus.UNKNOWN, systemUnknown.unreadStatus)
        assertTrue(executor.lockedUnreadSessionKeys.isEmpty())
        assertEquals(SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP, executor.phase)
    }

    @Test
    fun l07cSystemEntryDoesNotHidePrivateUnreadOrProveAnUnseenSuffix() {
        val executor = PrivateMessagesTraversalTaskExecutor()
        val system = candidate(0, "System", ChatUnreadStatus.UNREAD, selectionClass = "SYSTEM_ENTRY")
        val unread = candidate(1, "Private unread", ChatUnreadStatus.UNREAD)
        assertEquals(PrivateMessagesUnreadAdmissionDecision.CONTINUE_BOTTOM_POSITIONING,
            executor.evaluateUnreadAdmission(snapshot(system)))
        assertEquals(PrivateMessagesUnreadAdmissionDecision.CONTINUE_BOTTOM_POSITIONING,
            executor.evaluateUnreadAdmission(snapshot(system, unread)))
        assertEquals(setOf(key(unread)), executor.lockedUnreadSessionKeys)
        val bottom = snapshot(system).copy(windowGeneration = 1L,
            chatListCollectionRowCount = 2, chatListVisibleCollectionRows = listOf(1),
            chatListCanScrollForward = false, chatListCanScrollBackward = true)
        assertEquals(true, executor.collectionBoundaryEvidence(bottom, toTop = false))
        assertEquals(PrivateMessagesUnreadAdmissionDecision.WAIT_FOR_UNREAD_BOUNDARY_CONFIRMATION,
            executor.evaluateUnreadAdmission(bottom))
        assertEquals(PrivateMessagesUnreadAdmissionDecision.UNREAD_BOUNDARY_CONFIRMED,
            executor.evaluateUnreadAdmission(bottom))
        assertEquals(setOf(key(unread)), executor.lockedUnreadSessionKeys)
    }

    @Test
    fun l07cInvisibleRowsDoNotSupplyReadProofOrBlockAnOtherwiseCompleteReadViewport() {
        val executor = PrivateMessagesTraversalTaskExecutor()
        val hidden = candidate(1, "Hidden stale", ChatUnreadStatus.UNKNOWN,
            top = 1700, rowVisible = false, inViewport = false)
        val read = candidate(0, "Read", ChatUnreadStatus.READ)
        assertEquals(PrivateMessagesUnreadAdmissionDecision.CONTINUE_BOTTOM_POSITIONING,
            executor.evaluateUnreadAdmission(snapshot(hidden)))
        assertEquals(PrivateMessagesUnreadAdmissionDecision.CONTINUE_BOTTOM_POSITIONING,
            executor.evaluateUnreadAdmission(snapshot(read).copy(chatListInvalidRowBoundsCount = 1)))
        assertEquals(PrivateMessagesUnreadAdmissionDecision.WAIT_FOR_UNREAD_BOUNDARY_CONFIRMATION,
            executor.evaluateUnreadAdmission(snapshot(read, hidden)))
        assertEquals(PrivateMessagesUnreadAdmissionDecision.UNREAD_BOUNDARY_CONFIRMED,
            executor.evaluateUnreadAdmission(snapshot(read, hidden)))
        assertEquals(ChatUnreadStatus.UNKNOWN, hidden.unreadStatus)
    }

    @Test
    fun readViewportRequiresCompletePrivateEvidenceAndNeverIgnoresEdgeBadge() {
        val executor = PrivateMessagesTraversalTaskExecutor()
        val read = candidate(0, "Complete read", ChatUnreadStatus.READ)
        val clippedBadge = candidate(1, "Clipped badge", ChatUnreadStatus.UNKNOWN,
            top = 1530, badgePresent = true, rowHeight = 70, clippedAtEdge = true)
        assertEquals(PrivateMessagesUnreadAdmissionDecision.CONTINUE_BOTTOM_POSITIONING,
            executor.evaluateListSnapshot(snapshot(read, clippedBadge), false, 2).unreadAdmissionDecision)
        assertTrue(executor.unresolvedIncompleteUnreadKeys.isNotEmpty())
        assertFalse(executor.lockedUnreadSetFinalized)

        val other = PrivateMessagesTraversalTaskExecutor()
        val unclassifiedBadge = candidate(2, "Clipped unclassified", ChatUnreadStatus.UNKNOWN,
            top = 1530, badgePresent = true, rowHeight = 70, clippedAtEdge = true,
            selectionClass = "UNCLASSIFIED")
        assertEquals(PrivateMessagesUnreadAdmissionDecision.CONTINUE_BOTTOM_POSITIONING,
            other.evaluateUnreadAdmission(snapshot(read, unclassifiedBadge)))
        assertFalse(other.lockedUnreadSetFinalized)
        assertEquals(PrivateMessagesUnreadAdmissionDecision.CONTINUE_BOTTOM_POSITIONING,
            other.evaluateUnreadAdmission(snapshot(read).copy(chatListExtractionTruncated = true)))
        assertFalse(other.lockedUnreadSetFinalized)
        val onlyClipped = candidate(3, "Only clipped", ChatUnreadStatus.UNKNOWN,
            top = 1530, rowHeight = 70, clippedAtEdge = true)
        assertEquals(PrivateMessagesUnreadAdmissionDecision.CONTINUE_BOTTOM_POSITIONING,
            other.evaluateUnreadAdmission(snapshot(onlyClipped)))
        assertFalse(other.lockedUnreadSetFinalized)
    }

    @Test
    fun p6cRetryOriginalOnlyWhenFreshAndProvisionalAttemptDoesNotSuppressIt() {
        val executor = executorForLockedUnreadScan()
        val original = candidate(0, "Original", ChatUnreadStatus.UNREAD)
        val other = candidate(1, "Other", ChatUnreadStatus.UNREAD)
        val done = candidate(2, "Done", ChatUnreadStatus.UNREAD)
        val page = snapshot(original, other, done)
        executor.recordReturnViewportBeforeOpen(page)
        executor.attemptedSessionKeys += key(done)
        assertEquals(original, executor.evaluateListSnapshot(page, false, 2,
            preferredRetryKey = key(original)).nextCandidate)
        executor.attemptedSessionKeys += key(original)
        assertEquals(original, executor.nextFreshReturnCandidate(page,
            preferredRetryKey = key(original), provisionalAttemptKey = key(original)))
        assertEquals(other, executor.nextFreshReturnCandidate(page, preferredRetryKey = key(original)))
        executor.attemptedSessionKeys.remove(key(original))
        assertEquals(other, executor.nextFreshReturnCandidate(snapshot(other, done), preferredRetryKey = key(original)))
        assertTrue(key(original) in executor.pendingKnownUnreadKeys())
        assertEquals(setOf(key(done)), executor.attemptedSessionKeys)
        assertTrue(executor.lockedUnreadSetFinalized)
    }

    @Test
    fun p6bReorderedReturnUsesFreshBottomMostAndPreservesOriginalRound() {
        val executor = executorForLockedUnreadScan()
        val a = candidate(0, "A", ChatUnreadStatus.UNREAD, top = 100)
        val b = candidate(1, "B", ChatUnreadStatus.UNREAD, top = 400)
        val c = candidate(2, "C", ChatUnreadStatus.UNREAD, top = 700)
        val initial = snapshot(a, b, c)
        assertEquals(c, executor.evaluateListSnapshot(initial, false, 2).nextCandidate)
        executor.recordReturnViewportBeforeOpen(initial)
        executor.attemptedSessionKeys += key(c)

        val cMoved = candidate(0, "C", ChatUnreadStatus.UNREAD, top = 100)
        val aMoved = candidate(2, "A", ChatUnreadStatus.UNREAD, top = 700)
        val returned = snapshot(cMoved, b, aMoved)
        assertEquals(aMoved, executor.nextFreshReturnCandidate(returned))
        assertEquals(aMoved, executor.evaluateListSnapshot(returned, false, 2,
            allowExpectedSessionReturnViewportChange = true).nextCandidate)
        assertTrue(executor.hasPendingVisibleReturnWork(returned))
        executor.attemptedSessionKeys += key(a)
        assertEquals(b, executor.nextFreshReturnCandidate(returned))
        executor.attemptedSessionKeys += key(b)
        assertFalse(executor.hasPendingVisibleReturnWork(returned))
        assertTrue(executor.lockedUnreadSetFinalized)
        assertEquals(SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP, executor.phase)
    }

    @Test
    fun p6bPreScrollRetainsVisibleUnresolvedAndDoesNotRetireMissingCandidate() {
        val executor = executorForLockedUnreadScan()
        val pending = candidate(0, "Pending", ChatUnreadStatus.UNREAD)
        val incomplete = candidate(1, "Incomplete", ChatUnreadStatus.UNREAD, previewBoundsValid = false)
        val other = candidate(2, "Other", ChatUnreadStatus.READ)
        executor.recordReturnViewportBeforeOpen(snapshot(pending, incomplete, other))
        assertTrue(executor.hasPendingVisibleReturnWork(snapshot(incomplete, other)))
        assertEquals(null, executor.nextFreshReturnCandidate(snapshot(incomplete, other)))
        assertTrue(key(pending) in executor.pendingKnownUnreadKeys())
        assertTrue(executor.unresolvedIncompleteUnreadKeys.isNotEmpty())
        assertFalse(executor.hasPendingVisibleReturnWork(snapshot(other)))
        assertTrue(key(pending) in executor.pendingKnownUnreadKeys())
        val repaired = candidate(1, "Incomplete", ChatUnreadStatus.UNREAD)
        val returned = executor.evaluateListSnapshot(snapshot(pending, repaired, other), false, 2,
            allowExpectedSessionReturnViewportChange = true)
        assertEquals(repaired, returned.nextCandidate)
        assertTrue(executor.unresolvedIncompleteUnreadKeys.isEmpty())
    }

    @Test
    fun p6bVerifiedIdentityUpgradeKeepsVisitAttemptedUnderBothKeys() {
        val executor = PrivateMessagesTraversalTaskExecutor()
        val weak = candidate(0, "A", ChatUnreadStatus.UNREAD)
        val verified = candidate(0, "A", ChatUnreadStatus.UNREAD).apply {
            contactIdentity = ContactRowIdentity("snapshot", "temp", "verified", ContactIdentityConfidence.PLATFORM_ID_VERIFIED)
        }
        executor.attemptedSessionKeys += key(weak)
        executor.lockedUnreadSessionKeys += key(weak)
        executor.preserveAttemptAfterVerifiedIdentityUpgrade(key(weak), key(verified))
        assertEquals(setOf(key(weak), key(verified)), executor.attemptedSessionKeys)
        assertTrue(executor.pendingKnownUnreadKeys().isEmpty())
        assertEquals(null, executor.selectNextCandidate(listOf(verified)))
        assertEquals(null, executor.selectNextCandidate(listOf(weak)))
    }

    @Test
    fun p5ReturningScanAdmitsNewUnreadAndNeverReopensAttemptedOrUnknownRows() {
        val executor = executorForLockedUnreadScan()
        val attempted = candidate(0, "Attempted", ChatUnreadStatus.UNREAD)
        val newUnread = candidate(1, "New unread", ChatUnreadStatus.UNREAD)
        val unknown = candidate(2, "Unknown", ChatUnreadStatus.UNKNOWN)
        executor.attemptedSessionKeys += key(attempted)
        executor.lockedUnreadSessionKeys += key(attempted)
        val first = executor.evaluateListSnapshot(snapshot(attempted, newUnread, unknown), false, 2)
        assertEquals(newUnread, first.nextCandidate)
        assertEquals(setOf(key(attempted), key(newUnread)), executor.lockedUnreadSessionKeys)
        assertEquals(setOf(key(newUnread)), executor.pendingKnownUnreadKeys())
        assertEquals(setOf(key(unknown)), executor.unresolvedUnknownUnreadKeys)
        assertTrue(executor.normalInboxUnreadStateUnknown)
        assertTrue(executor.lockedUnreadSetFinalized)

        val restored = PrivateMessagesTraversalTaskExecutor().apply { restore(executor.checkpoint()) }
        restored.attemptedSessionKeys += key(newUnread)
        val movedUnknown = candidate(3, "Unknown", ChatUnreadStatus.UNREAD, top = 550)
        val next = restored.evaluateListSnapshot(snapshot(attempted, newUnread, movedUnknown), false, 2,
            allowExpectedSessionReturnViewportChange = true)
        assertEquals(movedUnknown, next.nextCandidate)
        assertTrue(restored.unresolvedUnknownUnreadKeys.isEmpty())
        assertFalse(restored.normalInboxUnreadStateUnknown)
        assertEquals(setOf(key(movedUnknown)), restored.pendingKnownUnreadKeys())
        assertEquals(setOf(key(attempted), key(newUnread)), restored.attemptedSessionKeys)
    }


    @Test
    fun p5ClippedUnreadRemainsPendingUntilCompleteAndReadDoesNotCountAsAttempt() {
        val executor = executorForLockedUnreadScan()
        val previouslyUnread = candidate(0, "Previously unread", ChatUnreadStatus.UNREAD)
        val healthy = candidate(1, "Other unread", ChatUnreadStatus.UNREAD)
        val clipped = candidate(2, "Edge unread", ChatUnreadStatus.UNREAD, top = 1530,
            rowHeight = 70, clippedAtEdge = true, badgePresent = true)
        executor.lockedUnreadSessionKeys += key(previouslyUnread)
        val first = executor.evaluateListSnapshot(snapshot(healthy, clipped), false, 2)
        assertEquals(healthy, first.nextCandidate)
        assertTrue(executor.unresolvedIncompleteUnreadKeys.isNotEmpty())
        assertTrue(key(previouslyUnread) in executor.pendingKnownUnreadKeys())
        assertFalse(key(clipped) in executor.attemptedSessionKeys)

        val complete = candidate(2, "Edge unread", ChatUnreadStatus.UNREAD, top = 400)
        val read = candidate(0, "Previously unread", ChatUnreadStatus.READ)
        val next = executor.evaluateListSnapshot(snapshot(read, healthy, complete), false, 2,
            allowExpectedSessionReturnViewportChange = true)
        assertEquals(complete, next.nextCandidate)
        assertTrue(executor.unresolvedIncompleteUnreadKeys.isEmpty())
        assertFalse(key(previouslyUnread) in executor.pendingKnownUnreadKeys())
        assertFalse(key(previouslyUnread) in executor.attemptedSessionKeys)
        assertTrue(key(complete) in executor.pendingKnownUnreadKeys())
    }

    @Test
    fun p5UnverifiedTapDoesNotBecomeProcessedWorkInRestoredCheckpoint() {
        val executor = executorForLockedUnreadScan()
        val pending = candidate(0, "Pending navigation", ChatUnreadStatus.UNREAD)
        executor.lockedUnreadSessionKeys += key(pending)
        executor.attemptedSessionKeys += setOf("already-processed", key(pending))
        executor.recordVerifiedViewport(snapshot(pending))
        executor.beginSession(pending, key(pending), null)
        executor.executionState = SessionManagerState.OPENING_SESSION
        val restored = PrivateMessagesTraversalTaskExecutor().apply { restore(executor.checkpoint()) }
        assertEquals(setOf("already-processed"), restored.attemptedSessionKeys)
        assertEquals(setOf(key(pending)), restored.pendingKnownUnreadKeys())
        assertEquals(pending, restored.evaluateListSnapshot(snapshot(pending), false, 2).nextCandidate)
    }

    @Test
    fun greetingPhysicalBoundaryDoesNotDependOnUnreadBusinessBoundary() {
        val row = candidate(3, "Read", ChatUnreadStatus.READ)
        val middle = snapshot(row).copy(
            windowGeneration = 1L,
            chatListCollectionRowCount = 20,
            chatListVisibleCollectionRows = listOf(5, 6, 7),
            chatListCanScrollForward = true,
            chatListCanScrollBackward = true
        )
        assertEquals(false, com.freedom.features.aireply.ports.ChatSessionManagementPolicy
            .greetingSearchBoundaryEvidence(middle, toTop = false))
        val bottom = middle.copy(
            chatListVisibleCollectionRows = listOf(17, 18, 19),
            chatListCanScrollForward = false
        )
        assertEquals(true, com.freedom.features.aireply.ports.ChatSessionManagementPolicy
            .greetingSearchBoundaryEvidence(bottom, toTop = false))
        assertEquals(false, com.freedom.features.aireply.ports.ChatSessionManagementPolicy
            .greetingSearchBoundaryEvidence(bottom, toTop = true))
        val top = middle.copy(
            chatListVisibleCollectionRows = listOf(0, 1, 2),
            chatListCanScrollBackward = false
        )
        assertEquals(true, com.freedom.features.aireply.ports.ChatSessionManagementPolicy
            .greetingSearchBoundaryEvidence(top, toTop = true))
        assertEquals(false, com.freedom.features.aireply.ports.ChatSessionManagementPolicy
            .greetingSearchBoundaryEvidence(top, toTop = false))
    }

    @Test
    fun greetingPhysicalBoundaryRejectsContradictoryIncompleteAndMissingProof() {
        val row = candidate(3, "Read", ChatUnreadStatus.READ)
        val bottom = snapshot(row).copy(
            windowGeneration = 1L,
            chatListCollectionRowCount = 20,
            chatListVisibleCollectionRows = listOf(17, 18, 19),
            chatListCanScrollForward = false,
            chatListCanScrollBackward = true
        )
        val policy = com.freedom.features.aireply.ports.ChatSessionManagementPolicy
        assertEquals(false, policy.greetingSearchBoundaryEvidence(
            bottom.copy(chatListCanScrollForward = true), toTop = false))
        assertEquals(null, policy.greetingSearchBoundaryEvidence(
            bottom.copy(chatListExtractionTruncated = true), toTop = false))
        assertEquals(null, policy.greetingSearchBoundaryEvidence(
            bottom.copy(chatListInvalidRowBoundsCount = 1), toTop = false))
        assertEquals(null, policy.greetingSearchBoundaryEvidence(
            bottom.copy(chatListVisibleCollectionRows = listOf(17, 17, 19)), toTop = false))
        assertEquals(null, policy.greetingSearchBoundaryEvidence(
            bottom.copy(chatListVisibleCollectionRows = emptyList()), toTop = false))
        assertEquals(null, policy.greetingSearchBoundaryEvidence(
            bottom.copy(chatListCanScrollBackward = false), toTop = false))
        assertEquals(null, policy.greetingSearchBoundaryEvidence(
            bottom.copy(windowGeneration = 0L), toTop = false))
        val withoutCollection = bottom.copy(
            chatListCollectionRowCount = null,
            chatListVisibleCollectionRows = emptyList()
        )
        assertEquals(true, policy.greetingSearchBoundaryEvidence(withoutCollection, toTop = false))
        assertEquals(null, policy.greetingSearchBoundaryEvidence(
            withoutCollection.copy(chatListCanScrollBackward = false), toTop = false))
        assertEquals(null, policy.greetingSearchBoundaryEvidence(
            withoutCollection.copy(chatListCanScrollForward = null), toTop = false))
    }


    @Test
    fun f02DecisionPacketIncludesBadgeAnomalyDiscoveredDuringSameObservation() {
        val executor = PrivateMessagesTraversalTaskExecutor().apply {
            initialUnreadGateSwipeCompleted = true
            phase = SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP
            lockedUnreadSetFinalized = true
        }
        val healthy = candidate(0, "Independent", ChatUnreadStatus.UNREAD)
        val unknown = candidate(1, "Badge pending", ChatUnreadStatus.UNKNOWN, badgePresent = true)
        val page = snapshot(healthy, unknown)
        val first = executor.evaluateListSnapshot(page, false, 2)
        assertEquals(healthy, first.nextCandidate)
        assertTrue(first.incompleteUnreadEvidenceBlocked)
        assertTrue(first.incompleteUnreadAllowsIndependentTraversal)
        assertEquals(1, executor.unresolvedIncompleteUnreadKeys.size)
        assertTrue(executor.unresolvedUnknownUnreadKeys.isEmpty())
        val repaired = candidate(1, "Badge pending", ChatUnreadStatus.UNREAD, badgePresent = true)
        val next = executor.evaluateListSnapshot(snapshot(healthy, repaired), false, 2)
        assertFalse(next.incompleteUnreadEvidenceBlocked)
        assertEquals(repaired, next.nextCandidate)
        assertTrue(key(repaired) in executor.pendingKnownUnreadKeys())
        assertTrue(executor.attemptedSessionKeys.isEmpty())
    }

    @Test
    fun f03RestoredContinuousScanDoesNotRequireStartupPositionCheck() {
        val alreadySent = candidate(0, "Already sent", ChatUnreadStatus.READ)
        val next = candidate(1, "Pending unread", ChatUnreadStatus.UNREAD)
        val current = snapshot(alreadySent, next)
        val original = PrivateMessagesTraversalTaskExecutor().apply {
            phase = SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP
            lockedUnreadSetFinalized = true
            initialUnreadGateSwipeCompleted = true
            initialInboxPositionCheckCompleted = false
            lockedUnreadSessionKeys += setOf(key(alreadySent), key(next))
            attemptedSessionKeys += key(alreadySent)
            prepareConfirmedSendReturnCheckpoint(runGeneration = checkpointRunGeneration, sendConfirmationId = "confirmed-prior-send", observedVisit = true, currentSessionKey = null)
            recordVerifiedViewport(current)
        }
        val restored = PrivateMessagesTraversalTaskExecutor().apply { restore(original.checkpoint()) }
        assertTrue(restored.isRestoredViewportCompatible(current))
        assertTrue(restored.hasRestoredViewportContinuity(current))
        val result = restored.evaluateListSnapshot(current, false, 2)
        assertEquals(null, result.unreadAdmissionDecision)
        assertEquals(next, result.nextCandidate)
        assertEquals(SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP, restored.phase)
        assertEquals(setOf(key(alreadySent)), restored.attemptedSessionKeys)
        assertEquals("confirmed-prior-send", restored.checkpointLastSuccessfulTaskId)
        assertFalse(restored.scanContinuityRecoveryPending)
    }

    @Test
    fun f03ReadViewportInMiddleIsOriginNeverExhaustion() {
        val executor = PrivateMessagesTraversalTaskExecutor()
        val current = snapshot(candidate(0, "Read suffix", ChatUnreadStatus.READ)).copy(
            windowGeneration = 1L,
            chatListCollectionRowCount = 10,
            chatListVisibleCollectionRows = listOf(4),
            chatListCanScrollForward = true,
            chatListCanScrollBackward = true
        )
        val first = executor.evaluateListSnapshot(current, false, 2)
        assertEquals(PrivateMessagesUnreadAdmissionDecision.WAIT_FOR_UNREAD_BOUNDARY_CONFIRMATION, first.unreadAdmissionDecision)
        assertFalse(executor.lockedUnreadSetFinalized)
        val second = executor.evaluateListSnapshot(current, false, 2)
        assertEquals(PrivateMessagesUnreadAdmissionDecision.UNREAD_BOUNDARY_CONFIRMED, second.unreadAdmissionDecision)
        assertEquals(SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP, executor.phase)
        assertTrue(executor.lockedUnreadSetFinalized)
        assertFalse(executor.atTop)
        assertEquals(null, second.nextCandidate)
    }

    private fun snapshot(vararg candidates: ChatListCandidateSnapshot) = ChatPageSnapshot(
        packageName = "com.immomo.momo",
        activityClass = "MaintabActivity",
        pageKind = com.freedom.features.aireply.ports.ChatPageKind.CHAT_LIST,
        scannedNodeCount = candidates.size,
        editableInputCount = 0,
        messageListCount = 0,
        sendActionCount = 0,
        messageRelatedViewIdCount = 0,
        hasChatTab = true,
        messageListTarget = null,
        inputFieldTarget = null,
        chatListViewport = ScreenRect(0, 0, 720, 1600),
        chatListCandidates = candidates.toList()
    )

    private fun candidate(
        rowIndex: Int,
        name: String,
        unread: ChatUnreadStatus,
        top: Int = 100 + rowIndex * 150,
        previewBoundsValid: Boolean = true,
        badgePresent: Boolean = false,
        rowHeight: Int = 140,
        clippedAtEdge: Boolean = false,
        selectionClass: String = "PRIVATE_CHAT",
        previewBounds: ScreenRect = ScreenRect(150, top + 50, 620, top + 90),
        previewBoundsIntersectViewport: Boolean = true,
        previewBoundsFullyInsideViewport: Boolean = true,
        rowVisible: Boolean = true,
        inViewport: Boolean = true,
        windowGeneration: Long = 1L,
        nameNodeVisible: Boolean = true,
        previewNodeVisible: Boolean = true
    ): ChatListCandidateSnapshot {
        val row = ScreenRect(0, top, 720, top + rowHeight)
        val nameBounds = ScreenRect(150, top + 10, 380, top + 40)
        return ChatListCandidateSnapshot(
            rowIndex = rowIndex,
            rowTarget = NodeTarget(
                WindowRef("com.immomo.momo", "MaintabActivity", windowGeneration, 1),
                NodePath(listOf(0, rowIndex)),
                expectedClassName = "android.widget.RelativeLayout"
            ),
            rowBounds = row,
            rowVisibleToUser = rowVisible,
            intersectsViewport = inViewport,
            fullyInsideViewport = inViewport,
            rowBoundsValid = true,
            avatarBounds = ScreenRect(20, top + 10, 110, top + 100),
            avatarPath = NodePath(listOf(0, rowIndex, 0)),
            nameText = name,
            nameSource = ChatNodeTextSource.NODE_TEXT,
            nameNodePath = NodePath(listOf(0, rowIndex, 1)),
            nameBounds = nameBounds,
            nameNodeVisibleToUser = nameNodeVisible,
            nameBoundsIntersectViewport = true,
            nameBoundsFullyInsideViewport = true,
            nameBoundsValid = true,
            previewText = "Preview $rowIndex",
            previewSource = ChatNodeTextSource.NODE_TEXT,
            previewNodePath = NodePath(listOf(0, rowIndex, 2)),
            previewBounds = previewBounds,
            previewNodeVisibleToUser = previewNodeVisible,
            previewBoundsIntersectViewport = previewBoundsIntersectViewport,
            previewBoundsFullyInsideViewport = previewBoundsFullyInsideViewport,
            previewBoundsValid = previewBoundsValid,
            timestampText = "10:20",
            timestampSource = ChatNodeTextSource.NODE_TEXT,
            timestampNodePath = null,
            timestampBounds = null,
            timestampNodeVisibleToUser = false,
            statusNewNodePresent = badgePresent,
            unreadStatus = unread,
            selectionClass = selectionClass,
            rowClippedAtViewportEdge = clippedAtEdge
        )
    }
}

class ChatMessageBatchStructureEvidenceTest {

    @Test
    fun structuralEvidenceIsSummarizedWithoutMessagePayload() {
        val evidence = ChatMessageStructureEvidence(
            rowIndex = 2,
            rowBounds = ScreenRect(0, 400, 720, 520),
            bodyViewId = "com.immomo.momo:id/message_tv_layouttextview",
            bodyViewClass = "view",
            bubbleBounds = ScreenRect(96, 400, 282, 520),
            avatarBounds = ScreenRect(15, 405, 105, 495)
        )
        val batch = ChatMessageBatch(
            status = MessageReadStatus.MESSAGE_TEXT_NOT_EXPOSED,
            windowSessionKey = "session",
            messages = emptyList(),
            scannedRowCount = 1,
            candidateRowCount = 0,
            truncated = false,
            capturedAtMillis = 1L,
            unexposedMessageTextViewCount = 1,
            messageStructureEvidence = listOf(evidence)
        )

        assertTrue(batch.summary().contains("状态=MESSAGE_TEXT_NOT_EXPOSED"))
        assertTrue(batch.summary().contains("未暴露正文的消息 View=1"))
        assertTrue(batch.summary().contains("结构消息行=1"))
        assertTrue(evidence.toString().contains("bubbleBounds=ScreenRect"))
        assertFalse(evidence.toString().contains("消息正文"))
    }

    @Test
    fun unavailableListReasonIsIncludedInSummary() {
        val batch = ChatMessageBatch(
            status = MessageReadStatus.MESSAGE_LIST_UNAVAILABLE,
            windowSessionKey = null,
            messages = emptyList(),
            scannedRowCount = 0,
            candidateRowCount = 0,
            truncated = false,
            capturedAtMillis = 1L,
            messageListUnavailableReason = "保存的消息列表节点路径在本次窗口树中无法解析"
        )
        assertTrue(batch.summary().contains("列表不可用原因="))
        assertTrue(batch.summary().contains("无法解析"))
    }
}

class AiReplyObservationRuntimeSnapshotRecoveryPolicyTest {
    private fun snapshot(
        kind: ChatPageKind = ChatPageKind.UNKNOWN,
        scanned: Int = 0,
        messageLists: Int = 0,
        editableInputs: Int = 0,
        sendActions: Int = 0,
        messageIds: Int = 0
    ) = ChatPageSnapshot(
        packageName = "com.immomo.momo",
        activityClass = "com.immomo.momo.maintab.MaintabActivity",
        pageKind = kind,
        scannedNodeCount = scanned,
        editableInputCount = editableInputs,
        messageListCount = messageLists,
        sendActionCount = sendActions,
        messageRelatedViewIdCount = messageIds,
        hasChatTab = false,
        messageListTarget = null,
        inputFieldTarget = null
    )

    @Test fun nullOrCompletelyEmptyUnknownSnapshotIsTransient() {
        val policy = AiReplySessionTraversalCoordinator(longArrayOf(100L, 200L))
        assertTrue(policy.isTransient(null))
        assertTrue(policy.isTransient(snapshot()))
    }

    @Test fun nonEmptyOrClassifiedSnapshotIsNotTreatedAsTransient() {
        val policy = AiReplySessionTraversalCoordinator(longArrayOf(100L, 200L))
        assertFalse(policy.isTransient(snapshot(scanned = 1)))
        assertFalse(policy.isTransient(snapshot(kind = ChatPageKind.CHAT_LIST)))
        assertFalse(policy.isTransient(snapshot(messageLists = 1)))
    }

    @Test fun recoveryUsesFastBackoffThenContinuesLowFrequencyWithoutHardStop() {
        val policy = AiReplySessionTraversalCoordinator(longArrayOf(500L, 1_000L, 2_000L, 5_000L, 10_000L))
        assertEquals(500L, policy.nextDelayMs(30_000L))
        assertEquals(1_000L, policy.nextDelayMs(30_000L))
        assertEquals(2_000L, policy.nextDelayMs(30_000L))
        assertEquals(5_000L, policy.nextDelayMs(30_000L))
        assertEquals(10_000L, policy.nextDelayMs(30_000L))
        assertEquals(30_000L, policy.nextDelayMs(30_000L))
        assertEquals(30_000L, policy.nextDelayMs(30_000L))
        assertTrue(policy.retryCount > 6)
        policy.reset()
        assertEquals(0, policy.retryCount)
        assertEquals(500L, policy.nextDelayMs(30_000L))
    }


    @Test fun aiSnapshotRetryUsesSameFastAndLongWaitStagesAsRecoveryScheduler() {
        val policy = AiReplySessionTraversalCoordinator(RecoveryScheduler.fastRetryDelaysMs())
        val observedDelays = (1..8).map { policy.nextDelayMs() }
        val sharedDelays = (1..8).map(RecoveryScheduler::readOnlyRetryDelayMs)
        assertEquals(sharedDelays, observedDelays)
        policy.reset()
        assertEquals(RecoveryScheduler.readOnlyRetryDelayMs(1), policy.nextDelayMs())
    }

    @Test fun recoveryGateRequiresTwoEqualFreshStructuralSamples() {
        val gate = PageRecoveryVerificationGate()
        val routeId = "AI_REPLY_MESSAGE_LIST_RECOVERY"
        assertFalse(gate.observe(routeId, "chat-list|rows=3"))
        assertEquals(1, gate.stableSamples(routeId))
        assertFalse(gate.observe(routeId, "chat-list|rows=4"))
        assertTrue(gate.observe(routeId, "chat-list|rows=4"))
        gate.reset(routeId)
        assertEquals(0, gate.stableSamples(routeId))
    }
}

class PrivateMessagesCheckpointRecoveryTest {
    private fun observedDetail(): ChatPageSnapshot {
        val window = WindowRef("com.immomo.momo", "ChatActivity", 2L, 3)
        return ChatPageSnapshot(
            packageName = "com.immomo.momo", activityClass = "ChatActivity",
            pageKind = ChatPageKind.CHAT_DETAIL_CANDIDATE, scannedNodeCount = 40,
            editableInputCount = 1, messageListCount = 1, sendActionCount = 1,
            messageRelatedViewIdCount = 1, hasChatTab = false,
            messageListTarget = NodeTarget(window, NodePath(listOf(1, 2))),
            inputFieldTarget = NodeTarget(window, NodePath(listOf(1, 3))),
            chatTitleText = "与Sample Contact对话"
        )
    }

    @Test
    fun r04cObservedVisitResumesExactPlatformKeyWithoutMovingInboxCursor() {
        val executor = PrivateMessagesTraversalTaskExecutor().apply {
            attemptedSessionKeys += "already-attempted"
            lockedUnreadSessionKeys += "original-unread"
            prepareConfirmedSendReturnCheckpoint(runGeneration = checkpointRunGeneration, sendConfirmationId = checkpointLastSuccessfulTaskId, observedVisit = false, currentSessionKey = "original-cursor")
            phase = SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP
        }
        val page = observedDetail()
        val key = ChatSessionManagementPolicy.stableSessionKeyForVerifiedContact("contact-A")
        val title = ChatSessionManagementPolicy.stableSessionKeyForTitle("Sample Contact")
        val requestKey = "a".repeat(64)
        val entry = UnfinishedPrivateSession(title, title, key, page.conversationIdentityKey()!!,
            100L, UnfinishedPrivateSessionDisposition.SEND_REVISIT_ELIGIBLE, requestKey)
        val before = executor.checkpoint().copy(unfinishedSessions = listOf(entry))
        executor.restore(before)
        assertTrue(executor.beginVerifiedObservedDetail(page, key, "Sample Contact", "new-window", 200L))
        assertTrue(executor.recoveringUnfinishedSession)
        assertEquals(entry, executor.currentUnfinishedSession())
        assertEquals(null, executor.currentSessionCandidate)
        assertFalse(executor.recordVerifiedVisitReplyRequestKey("b".repeat(64)))
        assertTrue(executor.recordVerifiedVisitReplyRequestKey(requestKey))
        assertEquals(before.nextCursorKey, executor.checkpoint().nextCursorKey)
        assertEquals(before.lockedUnreadSessionKeys, executor.checkpoint().lockedUnreadSessionKeys)
        assertTrue(executor.completeCurrentUnfinishedSession())
        assertTrue(executor.checkpoint().unfinishedSessions.isEmpty())
        assertTrue(executor.attemptedSessionKeys.containsAll(before.attemptedSessionKeys + key))
        assertEquals(before.nextCursorKey, executor.checkpoint().nextCursorKey)
        assertEquals(before.phase, executor.checkpoint().phase)
    }

    @Test
    fun r04cObservedVisitCannotInheritWeakOrDifferentSameTitleRecord() {
        val page = observedDetail()
        val key = ChatSessionManagementPolicy.stableSessionKeyForVerifiedContact("contact-A")
        val other = ChatSessionManagementPolicy.stableSessionKeyForVerifiedContact("contact-B")
        val title = ChatSessionManagementPolicy.stableSessionKeyForTitle("Sample Contact")
        val executor = PrivateMessagesTraversalTaskExecutor()
        for (verified in listOf(null, other)) {
            val entry = UnfinishedPrivateSession(title, title, verified, page.conversationIdentityKey()!!, 100L)
            val before = executor.checkpoint().copy(unfinishedSessions = listOf(entry))
            executor.restore(before)
            assertFalse(executor.beginVerifiedObservedDetail(page, key, "Sample Contact", "new-window", 200L))
            assertEquals(listOf(entry), executor.checkpoint().unfinishedSessions)
            assertEquals(null, executor.currentSessionKey)
        }
    }

    @Test
    fun restoreReplacesTransientAndTraversalState() {
        val executor = PrivateMessagesTraversalTaskExecutor().apply {
            attemptedSessionKeys += "old-attempt"
            lockedUnreadSessionKeys += "old-unread"
            currentSessionKey = "old-session"
            pendingScrollToTop = true
            phase = SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP
        }
        val checkpoint = PrivateMessagesTraversalCheckpoint(
            attemptedSessionKeys = setOf("restored-attempt"),
            lockedUnreadSessionKeys = setOf("restored-unread"),
            ambiguousSessionIdentityKeys = setOf("restored-ambiguous"),
            lastStableVisibleKeys = listOf("restored-unread@0,0,100,100"),
            phase = SessionListTraversalPhase.SEEKING_UNREAD_BOUNDARY.name,
            atTop = false,
            initialInboxPositionCheckCompleted = true,
            initialUnreadGateSwipeCompleted = true,
            lockedUnreadSetFinalized = true,
            normalInboxHadUnread = true,
            normalInboxUnreadStateUnknown = false,
            savedAtEpochMs = 100L
        )

        executor.restore(checkpoint)

        assertEquals(setOf("restored-attempt"), executor.attemptedSessionKeys)
        assertEquals(setOf("restored-unread"), executor.lockedUnreadSessionKeys)
        assertEquals("restored-unread@0,0,100,100", executor.lastStableSessionListVisibleKeys?.single())
        assertEquals(SessionListTraversalPhase.SEEKING_UNREAD_BOUNDARY, executor.phase)
        assertEquals(null, executor.currentSessionKey)
        assertFalse(executor.pendingScrollToTop)
    }

    @Test
    fun restoreKeepsOpaqueUnknownBlockersWithoutReusingUiHandles() {
        val executor = PrivateMessagesTraversalTaskExecutor().apply {
            normalInboxUnreadStateUnknown = true
            unresolvedUnknownUnreadKeys += "opaque-unknown-row"
            unknownUnreadViewportKeys += "opaque-row@0,100,720,240"
        }
        val snapshot = executor.checkpoint()
        val restored = PrivateMessagesTraversalTaskExecutor().apply { restore(snapshot) }

        assertEquals(setOf("opaque-unknown-row"), restored.unresolvedUnknownUnreadKeys)
        assertEquals(listOf("opaque-row@0,100,720,240"), restored.unknownUnreadViewportKeys)
        assertTrue(restored.normalInboxUnreadStateUnknown)
        assertEquals(snapshot.unresolvedUnknownUnreadKeys, restored.checkpoint().unresolvedUnknownUnreadKeys)
        assertEquals(snapshot.unknownUnreadViewportKeys, restored.checkpoint().unknownUnreadViewportKeys)
    }

    @Test
    fun emptyRestoredViewportDoesNotBlockInitialRecovery() {
        val executor = PrivateMessagesTraversalTaskExecutor()
        val checkpoint = PrivateMessagesTraversalCheckpoint(
            attemptedSessionKeys = emptySet(),
            lockedUnreadSessionKeys = emptySet(),
            ambiguousSessionIdentityKeys = emptySet(),
            lastStableVisibleKeys = emptyList(),
            phase = SessionListTraversalPhase.POSITIONING_AT_BOTTOM.name,
            atTop = false,
            initialInboxPositionCheckCompleted = false,
            initialUnreadGateSwipeCompleted = false,
            lockedUnreadSetFinalized = false,
            normalInboxHadUnread = false,
            normalInboxUnreadStateUnknown = false,
            savedAtEpochMs = 100L
        )

        executor.restore(checkpoint)

        assertTrue(executor.lastStableSessionListVisibleKeys.orEmpty().isEmpty())
        assertEquals(SessionListTraversalPhase.POSITIONING_AT_BOTTOM, executor.phase)
    }
}

class PrivateMessagesUnreadBoundaryCoverageTest {
    private fun viewport(first: Int, count: Int, total: Int, unread: Set<Int> = emptySet()) =
        snapshot(*(first until first + count).map { index ->
            candidate(index, "Contact $index",
                if (index in unread) ChatUnreadStatus.UNREAD else ChatUnreadStatus.READ,
                top = 100 + (index - first) * 150)
        }.toTypedArray()).copy(
            windowGeneration = 1L,
            chatListCollectionRowCount = total,
            chatListVisibleCollectionRows = (first until first + count).toList(),
            chatListCanScrollForward = first + count < total,
            chatListCanScrollBackward = first > 0
        )

    @Test
    fun emptyMultiViewportRoundCanReturnToTopAfterIndependentLowerProof() {
        val executor = PrivateMessagesTraversalTaskExecutor()
        val top = viewport(0, 2, 6)
        val middle = viewport(2, 2, 6)
        val bottom = viewport(4, 2, 6)
        assertEquals(PrivateMessagesUnreadAdmissionDecision.CONTINUE_BOTTOM_POSITIONING,
            executor.evaluateListSnapshot(top, false, 2).unreadAdmissionDecision)
        assertEquals(PrivateMessagesUnreadAdmissionDecision.CONTINUE_BOTTOM_POSITIONING,
            executor.evaluateListSnapshot(middle, false, 2).unreadAdmissionDecision)
        assertEquals(PrivateMessagesUnreadAdmissionDecision.WAIT_FOR_UNREAD_BOUNDARY_CONFIRMATION,
            executor.evaluateListSnapshot(bottom, false, 2).unreadAdmissionDecision)
        assertEquals(PrivateMessagesUnreadAdmissionDecision.UNREAD_BOUNDARY_CONFIRMED,
            executor.evaluateListSnapshot(bottom, false, 2).unreadAdmissionDecision)
        executor.pendingScrollBaseline = executor.scrollPositionKeys(bottom)
        executor.pendingScrollToTop = true
        executor.evaluateListSnapshot(middle, false, 2)
        executor.pendingScrollBaseline = executor.scrollPositionKeys(middle)
        executor.pendingScrollToTop = true
        assertEquals(PrivateMessagesScrollObservationDecision.TOP_BOUNDARY_CANDIDATE,
            executor.evaluateListSnapshot(top, false, 2).scrollDecision)
        executor.atTop = true // Simulate the existing delayed independent top confirmation.
        val result = executor.evaluateListSnapshot(top, false, 2)
        assertEquals(null, result.unreadAdmissionDecision)
        assertEquals(null, result.nextCandidate)
        assertTrue(executor.atTop)
        assertTrue(executor.lockedUnreadSetFinalized)
        assertFalse(executor.scanContinuityRecoveryPending)
    }

    @Test
    fun oldFinalizedEmptyCheckpointAtPartialTopMustReproveOriginWithoutRetiringLedger() {
        val top = viewport(0, 2, 6)
        val original = PrivateMessagesTraversalTaskExecutor().apply {
            phase = SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP
            lockedUnreadSetFinalized = true
            initialInboxPositionCheckCompleted = true
            initialUnreadGateSwipeCompleted = true
            atTop = true
            attemptedSessionKeys += "prior-attempt"
            prepareConfirmedSendReturnCheckpoint(runGeneration = checkpointRunGeneration, sendConfirmationId = "prior-confirmed-receipt", observedVisit = true, currentSessionKey = null)
            recordVerifiedViewport(top)
        }
        val saved = original.checkpoint()
        val restored = PrivateMessagesTraversalTaskExecutor().apply { restore(saved) }
        val result = restored.evaluateListSnapshot(top, false, 2)
        assertEquals(PrivateMessagesUnreadAdmissionDecision.CONTINUE_BOTTOM_POSITIONING, result.unreadAdmissionDecision)
        assertTrue(restored.scanContinuityRecoveryPending)
        assertFalse(restored.atTop)
        assertEquals(saved.attemptedSessionKeys, restored.attemptedSessionKeys)
        assertEquals(saved.lastSuccessfulTaskId, restored.checkpointLastSuccessfulTaskId)
        assertEquals(null, result.nextCandidate)
    }

    @Test
    fun provenSingleViewportStillAllowsNoUnreadWithoutGesture() {
        val executor = PrivateMessagesTraversalTaskExecutor().apply { atTop = true }
        val full = viewport(0, 2, 2)
        assertEquals(true, executor.collectionBoundaryEvidence(full, toTop = true))
        assertEquals(true, executor.collectionBoundaryEvidence(full, toTop = false))
        assertEquals(PrivateMessagesUnreadAdmissionDecision.WAIT_FOR_UNREAD_BOUNDARY_CONFIRMATION,
            executor.evaluateUnreadAdmission(full))
        assertEquals(PrivateMessagesUnreadAdmissionDecision.NO_UNREAD,
            executor.evaluateUnreadAdmission(full))
    }

    @Test
    fun middleReadOriginRemainsValidButAloneCannotProveEmptyPartialTop() {
        val executor = PrivateMessagesTraversalTaskExecutor()
        val middle = viewport(2, 2, 6)
        val top = viewport(0, 2, 6)
        assertEquals(PrivateMessagesUnreadAdmissionDecision.WAIT_FOR_UNREAD_BOUNDARY_CONFIRMATION,
            executor.evaluateListSnapshot(middle, false, 2).unreadAdmissionDecision)
        assertEquals(PrivateMessagesUnreadAdmissionDecision.UNREAD_BOUNDARY_CONFIRMED,
            executor.evaluateListSnapshot(middle, false, 2).unreadAdmissionDecision)
        executor.pendingScrollBaseline = executor.scrollPositionKeys(middle)
        executor.pendingScrollToTop = true
        executor.evaluateListSnapshot(top, false, 2)
        executor.atTop = true
        assertEquals(PrivateMessagesUnreadAdmissionDecision.CONTINUE_BOTTOM_POSITIONING,
            executor.evaluateListSnapshot(top, false, 2).unreadAdmissionDecision)
        assertFalse(executor.atTop)
    }

    @Test
    fun contradictoryForwardCapabilityDoesNotHideKnownLowerRows() {
        val executor = PrivateMessagesTraversalTaskExecutor()
        val partial = viewport(0, 2, 6).copy(chatListCanScrollForward = false)
        assertEquals(false, executor.collectionBoundaryEvidence(partial, toTop = false))
        repeat(2) {
            assertEquals(PrivateMessagesUnreadAdmissionDecision.CONTINUE_BOTTOM_POSITIONING,
                executor.evaluateListSnapshot(partial, false, 2).unreadAdmissionDecision)
            assertFalse(executor.lockedUnreadSetFinalized)
        }
    }

    private fun snapshot(vararg candidates: ChatListCandidateSnapshot) = ChatPageSnapshot(
        packageName = "com.immomo.momo",
        activityClass = "MaintabActivity",
        pageKind = com.freedom.features.aireply.ports.ChatPageKind.CHAT_LIST,
        scannedNodeCount = candidates.size,
        editableInputCount = 0,
        messageListCount = 0,
        sendActionCount = 0,
        messageRelatedViewIdCount = 0,
        hasChatTab = true,
        messageListTarget = null,
        inputFieldTarget = null,
        chatListViewport = ScreenRect(0, 0, 720, 1600),
        chatListCandidates = candidates.toList()
    )

    private fun candidate(
        rowIndex: Int,
        name: String,
        unread: ChatUnreadStatus,
        top: Int = 100 + rowIndex * 150,
        previewBoundsValid: Boolean = true,
        badgePresent: Boolean = false,
        rowHeight: Int = 140,
        clippedAtEdge: Boolean = false,
        selectionClass: String = "PRIVATE_CHAT",
        previewBounds: ScreenRect = ScreenRect(150, top + 50, 620, top + 90),
        previewBoundsIntersectViewport: Boolean = true,
        previewBoundsFullyInsideViewport: Boolean = true,
        rowVisible: Boolean = true,
        inViewport: Boolean = true,
        windowGeneration: Long = 1L,
        nameNodeVisible: Boolean = true,
        previewNodeVisible: Boolean = true
    ): ChatListCandidateSnapshot {
        val row = ScreenRect(0, top, 720, top + rowHeight)
        val nameBounds = ScreenRect(150, top + 10, 380, top + 40)
        return ChatListCandidateSnapshot(
            rowIndex = rowIndex,
            rowTarget = NodeTarget(
                WindowRef("com.immomo.momo", "MaintabActivity", windowGeneration, 1),
                NodePath(listOf(0, rowIndex)),
                expectedClassName = "android.widget.RelativeLayout"
            ),
            rowBounds = row,
            rowVisibleToUser = rowVisible,
            intersectsViewport = inViewport,
            fullyInsideViewport = inViewport,
            rowBoundsValid = true,
            avatarBounds = ScreenRect(20, top + 10, 110, top + 100),
            avatarPath = NodePath(listOf(0, rowIndex, 0)),
            nameText = name,
            nameSource = ChatNodeTextSource.NODE_TEXT,
            nameNodePath = NodePath(listOf(0, rowIndex, 1)),
            nameBounds = nameBounds,
            nameNodeVisibleToUser = nameNodeVisible,
            nameBoundsIntersectViewport = true,
            nameBoundsFullyInsideViewport = true,
            nameBoundsValid = true,
            previewText = "Preview $rowIndex",
            previewSource = ChatNodeTextSource.NODE_TEXT,
            previewNodePath = NodePath(listOf(0, rowIndex, 2)),
            previewBounds = previewBounds,
            previewNodeVisibleToUser = previewNodeVisible,
            previewBoundsIntersectViewport = previewBoundsIntersectViewport,
            previewBoundsFullyInsideViewport = previewBoundsFullyInsideViewport,
            previewBoundsValid = previewBoundsValid,
            timestampText = "10:20",
            timestampSource = ChatNodeTextSource.NODE_TEXT,
            timestampNodePath = null,
            timestampBounds = null,
            timestampNodeVisibleToUser = false,
            statusNewNodePresent = badgePresent,
            unreadStatus = unread,
            selectionClass = selectionClass,
            rowClippedAtViewportEdge = clippedAtEdge
        )
    }
}

class ChatMessageReadCoordinatorTest {


    @Test
    fun newVisitAndReadInvalidationRejectPreviousWorkerEvenInSameWindow() {
        val scheduler = SharedMessageReadScheduler()
        val page = snapshot("same-chat")
        val port = SharedTestMessagePort()
        val coordinator = coordinator(scheduler, port, inspect = { page })
        val originalVisit = coordinator.draftVisitToken
        coordinator.deferredPrivateReadReturnVisit = originalVisit
        var oldDeliveries = 0
        assertTrue(coordinator.requestOcr(page, 10, onTimeout = {}, onFailure = {}) { _, _ ->
            oldDeliveries++
        })
        val oldAdmission = requireNotNull(port.workerAdmission)
        val oldCallback = requireNotNull(port.pendingCallback)
        var admissionCancelled = false
        val admissionGeneration = coordinator.ocrAdmissionRetryGeneration
        coordinator.ocrAdmissionRetryTask = ScheduledTask { admissionCancelled = true }
        coordinator.ocrAdmissionRetryAttempt = 2

        coordinator.renewVisit()
        coordinator.invalidateMessageReadTransaction()
        assertTrue(coordinator.draftVisitToken != originalVisit)
        assertEquals(null, coordinator.deferredPrivateReadReturnVisit)
        assertTrue(admissionCancelled)
        assertEquals(admissionGeneration + 1L, coordinator.ocrAdmissionRetryGeneration)
        assertEquals(0, coordinator.ocrAdmissionRetryAttempt)
        assertEquals(null, coordinator.ocrAdmissionRetryTask)
        assertFalse(oldAdmission())
        assertTrue(coordinator.requestOcr(page, 10, onTimeout = {}, onFailure = {}) { _, _ -> })
        val replacement = requireNotNull(port.workerAdmission)
        oldCallback(batch())
        scheduler.runNext(0L)
        assertEquals(0, oldDeliveries)
        assertTrue(replacement())
        assertTrue(coordinator.isInFlight)
    }

    @Test
    fun retryCleanupCancelsOriginalHandlesAndResetsOnlyTheirBudgets() {
        val page = snapshot("same-chat")
        val cancelled = mutableListOf<String>()
        var scheduledHandle = 0
        val scheduler = object : TaskScheduler {
            override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask {
                val label = if (scheduledHandle++ == 0) "greeting" else "private"
                return ScheduledTask { cancelled += label }
            }
        }
        val coordinator = coordinator(scheduler, SharedTestMessagePort(), inspect = { page })
        val failure = com.freedom.features.aireply.ai.AiReplyPreSendModelFailure(
            requestId = "failed-request",
            requestKey = "failed-key",
            conversationKey = "conversation",
            windowSessionKey = "window",
            visitToken = coordinator.draftVisitToken,
            taskLease = null,
            reasonCode = "MODEL_DECISION_MODEL_CALL_FAILED",
            attempts = 1,
            retryDelayMs = 30_000L,
            readyToDefer = false
        )
        coordinator.recordGreetingModelFailure(failure)
        assertTrue(coordinator.scheduleGreetingModelFailureRetry(30_000L) {})
        coordinator.recordPrivateModelFailure(failure)
        assertTrue(coordinator.schedulePrivateModelFailureRetry(30_000L) {})
        coordinator.draftRetryTask = ScheduledTask { cancelled += "draft" }
        coordinator.draftReadRetries = 2
        coordinator.privateOcrRecoveryAttempt = 3
        coordinator.messageReadRetryTask = ScheduledTask { cancelled += "list" }
        coordinator.messageReadRetryCount = 2

        coordinator.clearGreetingModelFailureRetry()
        assertEquals(listOf("greeting"), cancelled)
        assertEquals(null, coordinator.greetingModelFailureRecovery)
        assertEquals(null, coordinator.greetingModelFailureRecoveryTask)
        assertTrue(coordinator.privateModelFailureRecovery === failure)
        coordinator.clearPrivateReadAndModelRetry()
        assertEquals(listOf("greeting", "draft", "private"), cancelled)
        assertEquals(null, coordinator.privateModelFailureRecovery)
        assertEquals(null, coordinator.privateModelFailureRecoveryTask)
        assertEquals(null, coordinator.draftRetryTask)
        assertEquals(0, coordinator.draftReadRetries)
        assertEquals(0, coordinator.privateOcrRecoveryAttempt)
        assertFalse(coordinator.privateModelRetryAwaitingDraft)
        assertEquals(2, coordinator.messageReadRetryCount)
        coordinator.cancelMessageReadRetry()
        assertEquals(listOf("greeting", "draft", "private", "list"), cancelled)
        assertEquals(null, coordinator.messageReadRetryTask)
        assertEquals(0, coordinator.messageReadRetryCount)
    }

    @Test
    fun modelFailureRetryLanesKeepIndependentStateAndRejectSupersededCallbacks() {
        val scheduler = SharedMessageReadScheduler()
        val page = snapshot("same-chat")
        val coordinator = coordinator(scheduler, SharedTestMessagePort(), inspect = { page })
        fun failure(id: String) = com.freedom.features.aireply.ai.AiReplyPreSendModelFailure(
            requestId = id,
            requestKey = "$id-key",
            conversationKey = "conversation",
            windowSessionKey = "window",
            visitToken = coordinator.draftVisitToken,
            taskLease = null,
            reasonCode = "MODEL_DECISION_MODEL_CALL_FAILED",
            attempts = 1,
            retryDelayMs = 30_000L,
            readyToDefer = false
        )
        val oldPrivate = failure("old-private")
        val currentPrivate = failure("current-private")
        val greeting = failure("greeting")
        var oldPrivateCallbacks = 0
        var currentPrivateCallbacks = 0
        var greetingCallbacks = 0

        coordinator.recordPrivateModelFailure(oldPrivate)
        coordinator.schedulePrivateModelFailureRetry(30_000L) { oldPrivateCallbacks++ }
        coordinator.recordPrivateModelFailure(currentPrivate)
        coordinator.schedulePrivateModelFailureRetry(20_000L) {
            currentPrivateCallbacks++
            assertTrue(coordinator.completePrivateModelFailureRetry(it, awaitingDraft = true))
        }
        coordinator.recordGreetingModelFailure(greeting)
        coordinator.scheduleGreetingModelFailureRetry(40_000L) { greetingCallbacks++ }

        scheduler.runCancelled(30_000L)
        assertEquals(0, oldPrivateCallbacks)
        assertSame(currentPrivate, coordinator.privateModelFailureRecovery)
        assertSame(greeting, coordinator.greetingModelFailureRecovery)
        assertTrue(coordinator.privateModelFailureRecoveryTask != null)
        assertTrue(coordinator.greetingModelFailureRecoveryTask != null)

        scheduler.runNext(20_000L)
        assertEquals(1, currentPrivateCallbacks)
        assertEquals(0, greetingCallbacks)
        assertNull(coordinator.privateModelFailureRecovery)
        assertTrue(coordinator.privateModelRetryAwaitingDraft)
        assertSame(greeting, coordinator.greetingModelFailureRecovery)
        scheduler.runNext(40_000L)
        assertEquals(1, greetingCallbacks)
    }

    @Test
    fun failedPrivateModelRetrySchedulingLeavesTheLaneRearmable() {
        val page = snapshot("same-chat")
        var failScheduling = false
        var oldTaskCancelled = false
        val scheduler = object : TaskScheduler {
            override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask {
                if (failScheduling) error("scheduler unavailable")
                return ScheduledTask { oldTaskCancelled = true }
            }
        }
        val coordinator = coordinator(scheduler, SharedTestMessagePort(), inspect = { page })
        val failure = com.freedom.features.aireply.ai.AiReplyPreSendModelFailure(
            requestId = "retryable-failure",
            requestKey = "retryable-failure-key",
            conversationKey = "conversation",
            windowSessionKey = "window",
            visitToken = coordinator.draftVisitToken,
            taskLease = null,
            reasonCode = "MODEL_DECISION_MODEL_CALL_FAILED",
            attempts = 1,
            retryDelayMs = 30_000L,
            readyToDefer = false
        )
        coordinator.recordPrivateModelFailure(failure)
        assertTrue(coordinator.schedulePrivateModelFailureRetry(30_000L) {})

        failScheduling = true
        assertFailsWith<IllegalStateException> {
            coordinator.schedulePrivateModelFailureRetry(1_000L) {}
        }
        assertTrue(oldTaskCancelled)
        assertNull(coordinator.privateModelFailureRecoveryTask)
        assertSame(failure, coordinator.privateModelFailureRecovery)

        failScheduling = false
        assertTrue(coordinator.schedulePrivateModelFailureRetry(2_000L) {})
        assertTrue(coordinator.privateModelFailureRecoveryTask != null)
    }

    @Test
    fun invalidationRevokesWorkerAdmissionForBothOcrPurposesAndNeverRevivesOldRead() {
        val scheduler = SharedMessageReadScheduler()
        val page = snapshot("same-chat")
        val port = SharedTestMessagePort()
        val coordinator = coordinator(scheduler, port, inspect = { page })
        assertTrue(coordinator.requestOcr(page, 10, onTimeout = {}, onFailure = {}) { _, _ ->
            error("invalidated read must not reach business")
        })
        val old = requireNotNull(port.workerAdmission)
        val oldCallback = requireNotNull(port.pendingCallback)
        assertTrue(old())
        coordinator.invalidatePending()
        assertEquals(1, port.ocrReuseInvalidations)
        assertFalse(old())
        assertTrue(coordinator.requestOcr(page, 10, onTimeout = {}, onFailure = {},
            sendConfirmation = true) { _, _ -> })
        val replacement = requireNotNull(port.workerAdmission)
        assertTrue(replacement())
        assertFalse(old())
        oldCallback(batch())
        scheduler.runNext(0L)
        assertTrue(replacement())
        scheduler.runNext(ChatMessageReadCoordinator.DEFAULT_CALLBACK_TIMEOUT_MS)
        assertEquals(2, port.ocrReuseInvalidations)
        assertFalse(replacement())
        assertFalse(old())
    }

    @Test
    fun onlySendConfirmationUsesTheDedicatedReadPurpose() {
        val scheduler = SharedMessageReadScheduler()
        val page = snapshot("send-proof")
        val port = SharedTestMessagePort()
        val coordinator = coordinator(scheduler, port, inspect = { page })
        assertTrue(coordinator.requestOcr(page, 10, onTimeout = {}, onFailure = {}) { _, _ -> })
        assertEquals(0, port.sendProofReads)
        requireNotNull(port.pendingCallback)(batch())
        scheduler.runNext(0L)
        assertTrue(coordinator.requestOcr(page, 10, onTimeout = {}, onFailure = {},
            sendConfirmation = true) { _, _ -> })
        assertEquals(1, port.sendProofReads)
        requireNotNull(port.pendingCallback)(batch())
        scheduler.runNext(0L)
        assertFalse(coordinator.isInFlight)
    }

    @Test
    fun confirmedBaselineObservationIsForwardedOnlyForExplicitSegmentPreparation() {
        val scheduler = SharedMessageReadScheduler()
        val page = snapshot("send-proof")
        val port = SharedTestMessagePort()
        val coordinator = coordinator(scheduler, port, inspect = { page })
        assertTrue(coordinator.requestOcr(page, 10, onTimeout = {}, onFailure = {},
            sendConfirmation = true, confirmedBaselineObservationId = "confirmed-batch") { _, _ -> })
        assertEquals("confirmed-batch", port.confirmedBaselineObservationId)
        requireNotNull(port.pendingCallback)(batch())
        scheduler.runNext(0L)
        assertTrue(coordinator.requestOcr(page, 10, onTimeout = {}, onFailure = {},
            sendConfirmation = true) { _, _ -> })
        assertEquals(null, port.confirmedBaselineObservationId)
        requireNotNull(port.pendingCallback)(batch())
        scheduler.runNext(0L)
        assertFalse(coordinator.isInFlight)
    }

    @Test
    fun structuralContinuationOwnsOcrUntilSchedulerDeliveryWithoutReplayingPendingSnapshots() {
        val page = snapshot("same-chat")
        val scheduler = SharedMessageReadScheduler()
        val port = SharedTestMessagePort()
        var delivered = 0
        lateinit var coordinator: ChatMessageReadCoordinator
        coordinator = coordinator(scheduler, port, inspect = { page }, onResult = { requested, _, _ ->
            assertTrue(coordinator.requestOcr(requested, 10, onTimeout = {}, onFailure = {}) { _, fresh ->
                assertTrue(fresh)
                delivered++
            })
        })
        coordinator.request(page)
        coordinator.request(snapshot("queued-layout-change"))
        requireNotNull(port.pendingCallback)(batch())
        scheduler.runNext(0L)
        assertEquals(2, port.requestedSnapshots.size)
        assertTrue(coordinator.isInFlight)
        repeat(300) { coordinator.request(page) }
        assertFalse(coordinator.requestOcr(page, 10, onTimeout = {}, onFailure = {}) { _, _ ->
            error("duplicate OCR must not be started")
        })
        val callback = requireNotNull(port.pendingCallback)
        callback(batch())
        callback(batch())
        repeat(300) { coordinator.request(page) }
        assertTrue(coordinator.isInFlight)
        assertEquals(2, port.requestedSnapshots.size)
        scheduler.runNext(0L)
        assertEquals(1, delivered)
        assertFalse(coordinator.isInFlight)
        assertEquals(2, port.requestedSnapshots.size)
    }


    @Test
    fun timedOutOcrCanStartFreshStructuralObservationAndRejectLateOcrResult() {
        val scheduler = SharedMessageReadScheduler()
        val page = snapshot("original-detail")
        val refreshed = snapshot("fresh-detail")
        val port = SharedTestMessagePort()
        var validated = 0
        lateinit var coordinator: ChatMessageReadCoordinator
        coordinator = coordinator(scheduler, port, inspect = { refreshed },
            current = { requested, _, active -> requested == refreshed && active == refreshed },
            onResult = { _, _, _ -> validated++ })
        assertTrue(coordinator.requestOcr(page, 10,
            onTimeout = { coordinator.request(refreshed) },
            onFailure = { error("unexpected read failure") }) { _, _ ->
            error("expired OCR cannot become a business result")
        })
        val expiredCallback = requireNotNull(port.pendingCallback)
        scheduler.runNext(ChatMessageReadCoordinator.DEFAULT_CALLBACK_TIMEOUT_MS)
        assertTrue(coordinator.isInFlight)
        // The OCR fake delegates into the structural fake and also records the initial frame.
        assertEquals(listOf(page, refreshed), port.requestedSnapshots)
        expiredCallback(batch())
        assertTrue(coordinator.isInFlight)
        val freshCallback = requireNotNull(port.pendingCallback)
        freshCallback(batch())
        // The callback delivery can be queued; drain only the current read's 0ms callbacks.
        // A cancelled OCR completion must never close this fresh structural transaction.
        while (scheduler.pendingDelays().contains(0L)) scheduler.runNext(0L)
        assertEquals(1, validated)
        assertFalse(coordinator.isInFlight)
    }

    @Test
    fun ocrTimeoutAndLateCallbackCannotReleaseNewRead() {
        val page = snapshot("same-chat")
        val scheduler = SharedMessageReadScheduler()
        val port = SharedTestMessagePort()
        var timeouts = 0
        var delivered = 0
        val coordinator = coordinator(scheduler, port, inspect = { page })
        assertTrue(coordinator.requestOcr(page, 10, onTimeout = { timeouts++ }, onFailure = {}) { _, _ ->
            error("timed out OCR must not reach business")
        })
        val old = requireNotNull(port.pendingCallback)
        scheduler.runNext(ChatMessageReadCoordinator.DEFAULT_CALLBACK_TIMEOUT_MS)
        assertEquals(1, timeouts)
        assertTrue(coordinator.requestOcr(page, 10, onTimeout = {}, onFailure = {}) { _, _ -> delivered++ })
        old(batch())
        scheduler.runNext(0L)
        assertTrue(coordinator.isInFlight)
        assertEquals(0, delivered)
        requireNotNull(port.pendingCallback)(batch())
        scheduler.runNext(0L)
        assertEquals(1, delivered)
        assertFalse(coordinator.isInFlight)
    }

    @Test
    fun invalidatingOcrDropsAlreadyQueuedResultWithoutClosingReplacementRead() {
        val page = snapshot("same-chat")
        val scheduler = SharedMessageReadScheduler()
        val port = SharedTestMessagePort()
        var delivered = 0
        val coordinator = coordinator(scheduler, port, inspect = { page })
        assertTrue(coordinator.requestOcr(page, 10, onTimeout = {}, onFailure = {}) { _, _ ->
            error("old generation")
        })
        requireNotNull(port.pendingCallback)(batch())
        coordinator.invalidatePending()
        assertTrue(coordinator.requestOcr(page, 10, onTimeout = {}, onFailure = {}) { _, _ -> delivered++ })
        scheduler.runNext(0L)
        assertTrue(coordinator.isInFlight)
        requireNotNull(port.pendingCallback)(batch())
        scheduler.runNext(0L)
        assertEquals(1, delivered)
    }

    @Test
    fun synchronousAdapterCallbackRemainsSynchronous() {
        val snapshot = snapshot("sync")
        val batch = batch()
        val port = SharedTestMessagePort().apply { synchronousResult = batch }
        var delivered = 0
        var activePageInspections = 0
        val coordinator = coordinator(
            port = port,
            inspect = { activePageInspections++; snapshot },
            onResult = { requested, result, active ->
                assertEquals(snapshot, requested)
                assertEquals(batch, result)
                assertEquals(snapshot, active)
                delivered++
            }
        )

        coordinator.request(snapshot)

        assertEquals(1, delivered)
        assertEquals(0, activePageInspections)
        assertFalse(coordinator.isInFlight)
    }

    @Test
    fun asynchronousCallbackIsHandedToSchedulerAndCancelsTimeoutImmediately() {
        val snapshot = snapshot("async")
        val scheduler = SharedMessageReadScheduler()
        val port = SharedTestMessagePort()
        var delivered = 0
        val coordinator = coordinator(
            scheduler = scheduler,
            port = port,
            inspect = { snapshot },
            onResult = { _, _, _ -> delivered++ }
        )

        coordinator.request(snapshot)
        val callback = requireNotNull(port.pendingCallback)
        assertTrue(coordinator.isInFlight)
        assertEquals(listOf(ChatMessageReadCoordinator.DEFAULT_CALLBACK_TIMEOUT_MS), scheduler.pendingDelays())

        callback(batch())

        assertEquals(0, delivered)
        assertEquals(listOf(0L), scheduler.pendingDelays())
        scheduler.runNext(0L)
        assertEquals(1, delivered)
        assertFalse(coordinator.isInFlight)
    }



    @Test
    fun timeoutInvalidatesLateCallbackAndRunsTimeoutHandlerOnce() {
        val snapshot = snapshot("timeout")
        val scheduler = SharedMessageReadScheduler()
        val port = SharedTestMessagePort()
        var delivered = 0
        var timeouts = 0
        val coordinator = coordinator(
            scheduler = scheduler,
            port = port,
            inspect = { snapshot },
            onResult = { _, _, _ -> delivered++ },
            onTimeout = { timeout ->
                assertEquals(ChatMessageReadCoordinator.DEFAULT_CALLBACK_TIMEOUT_MS, timeout)
                timeouts++
            }
        )

        coordinator.request(snapshot)
        scheduler.runNext(ChatMessageReadCoordinator.DEFAULT_CALLBACK_TIMEOUT_MS)
        assertEquals(1, timeouts)
        assertFalse(coordinator.isInFlight)

        requireNotNull(port.pendingCallback)(batch())
        scheduler.runNext(0L)
        assertEquals(0, delivered)
        assertEquals(1, timeouts)
    }

    @Test
    fun adapterExceptionClosesRequestAndCancelsWatchdog() {
        val snapshot = snapshot("exception")
        val scheduler = SharedMessageReadScheduler()
        val port = SharedTestMessagePort().apply { throwOnRead = true }
        var failures = 0
        val coordinator = coordinator(
            scheduler = scheduler,
            port = port,
            inspect = { snapshot },
            onFailure = { failures++ }
        )

        coordinator.request(snapshot)

        assertEquals(1, failures)
        assertFalse(coordinator.isInFlight)
        assertTrue(scheduler.pendingDelays().isEmpty())
    }

    @Test
    fun rejectedTimeoutScheduleClosesReadBeforeAdapterDispatch() {
        val snapshot = snapshot("scheduler-rejected")
        val scheduler = object : TaskScheduler {
            override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask =
                throw java.util.concurrent.RejectedExecutionException("looper stopped")
        }
        val port = SharedTestMessagePort()
        var failures = 0
        val coordinator = coordinator(scheduler = scheduler, port = port, inspect = { snapshot },
            onFailure = { failures++ })

        assertFalse(coordinator.requestOcr(snapshot, 10, onTimeout = {}, onFailure = { failures++ }) { _, _ -> })
        assertEquals(1, failures)
        assertFalse(coordinator.isInFlight)
        assertNull(port.pendingCallback)
        assertTrue(port.requestedSnapshots.isEmpty())
    }



    @Test
    fun invalidationRejectsCallbackFromPreviousTaskGeneration() {
        val snapshot = snapshot("invalidated")
        val scheduler = SharedMessageReadScheduler()
        val port = SharedTestMessagePort()
        var delivered = 0
        val coordinator = coordinator(
            scheduler = scheduler,
            port = port,
            inspect = { snapshot },
            onResult = { _, _, _ -> delivered++ }
        )

        coordinator.request(snapshot)
        coordinator.invalidatePending()
        requireNotNull(port.pendingCallback)(batch())
        scheduler.runNext(0L)

        assertEquals(0, delivered)
        assertFalse(coordinator.isInFlight)
        assertTrue(scheduler.pendingDelays().isEmpty())
    }

    @Test
    fun staleActivePageCannotReachBusinessResultCallback() {
        val requested = snapshot("requested")
        val active = snapshot("different-active-page")
        val scheduler = SharedMessageReadScheduler()
        val port = SharedTestMessagePort()
        var delivered = 0
        val coordinator = coordinator(
            scheduler = scheduler,
            port = port,
            inspect = { active },
            current = { _, _, _ -> false },
            onResult = { _, _, _ -> delivered++ }
        )

        coordinator.request(requested)
        requireNotNull(port.pendingCallback)(batch())
        scheduler.runNext(0L)

        assertEquals(0, delivered)
    }

    @Test
    fun rejectedStructureReadRetiresQueuedSnapshotWhenOwnerRequestsFreshProof() {
        val first = snapshot("send-proof")
        val queued = snapshot("old-queued-page")
        val scheduler = SharedMessageReadScheduler()
        val port = SharedTestMessagePort()
        var rejected = 0
        var delivered = 0
        val coordinator = coordinator(
            scheduler = scheduler,
            port = port,
            inspect = { first },
            current = { _, _, _ -> false },
            onResult = { _, _, _ -> delivered++ },
            onRejected = { rejected++; true }
        )
        coordinator.request(first)
        coordinator.request(queued)
        val callback = requireNotNull(port.pendingCallback)
        callback(batch())
        scheduler.runNext(0L)
        assertEquals(1, rejected)
        assertEquals(0, delivered)
        assertEquals(listOf(first), port.requestedSnapshots)
        assertFalse(coordinator.isInFlight)
        callback(batch())
        assertEquals(1, rejected)
        assertTrue(scheduler.pendingDelays().isEmpty())
    }

    @Test
    fun receivedGreetingsReadOnlyResultDoesNotDrainQueuedPrivateSnapshotWhenOwnerSaysHold() {
        val first = snapshot("greetings-detail")
        val pending = snapshot("private-detail")
        val scheduler = SharedMessageReadScheduler()
        val port = SharedTestMessagePort()
        val coordinator = coordinator(
            scheduler = scheduler,
            port = port,
            inspect = { first },
            shouldDrain = { false }
        )

        coordinator.request(first)
        coordinator.request(pending)
        requireNotNull(port.pendingCallback)(batch())
        scheduler.runNext(0L)

        assertEquals(1, port.requestedSnapshots.size)
        assertFalse(coordinator.isInFlight)
    }

    private fun coordinator(
        scheduler: TaskScheduler = SharedMessageReadScheduler(),
        port: SharedTestMessagePort,
        inspect: () -> ChatPageSnapshot?,
        allowed: () -> Boolean = { true },
        current: (ChatPageSnapshot, ChatMessageBatch, ChatPageSnapshot) -> Boolean = { _, _, _ -> true },
        shouldDrain: () -> Boolean = { true },
        onResult: (ChatPageSnapshot, ChatMessageBatch, ChatPageSnapshot) -> Unit = { _, _, _ -> },
        onTimeout: (Long) -> Unit = {},
        onFailure: () -> Unit = {},
        onRejected: () -> Boolean = { false }
    ) = ChatMessageReadCoordinator(
        scheduler = scheduler,
        messagePort = port,
        isReadRequestAllowed = allowed,
        inspectActivePage = inspect,
        isResultCurrent = current,
        shouldDrainPendingSnapshot = shouldDrain,
        onValidatedResult = onResult,
        onTimeout = onTimeout,
        onAdapterFailure = onFailure,
        onRejectedResult = onRejected
    )

    private fun snapshot(activity: String) = ChatPageSnapshot(
        packageName = "com.immomo.momo",
        activityClass = activity,
        pageKind = ChatPageKind.UNKNOWN,
        scannedNodeCount = 0,
        editableInputCount = 0,
        messageListCount = 0,
        sendActionCount = 0,
        messageRelatedViewIdCount = 0,
        hasChatTab = false,
        messageListTarget = null,
        inputFieldTarget = null
    )

    private fun batch(capturedAt: Long = 10L) = ChatMessageBatch(
        status = MessageReadStatus.EMPTY_CONFIRMED,
        windowSessionKey = null,
        messages = emptyList(),
        scannedRowCount = 0,
        candidateRowCount = 0,
        truncated = false,
        capturedAtMillis = capturedAt
    )



}











/** Same scheduler/port fixture semantics as the existing read-coordinator tests. */

class R02MessageReadTraceTest {
    @Test
    fun timedOutReadLateCallbackAndDuplicateResultDoNotReachNewBusinessRead() {
        val scheduler = SharedMessageReadScheduler()
        val port = SharedTestMessagePort()
        val page = snapshot("fixture")
        val trace = mutableListOf<String>()
        val reader = coordinator(scheduler, port, { page },
            onResult = { _, batch, _ -> trace += "result:${batch.capturedAtMillis}" },
            onTimeout = { delay -> trace += "timeout:$delay" })
        reader.request(page)
        val old = requireNotNull(port.pendingCallback)
        trace += "first:${reader.isInFlight}"
        scheduler.runNext(ChatMessageReadCoordinator.DEFAULT_CALLBACK_TIMEOUT_MS)
        trace += "after-timeout:${reader.isInFlight}"
        old(batch(1L))
        scheduler.runNext(0L)
        trace += "after-late:${reader.isInFlight}"
        reader.request(page)
        val fresh = requireNotNull(port.pendingCallback)
        fresh(batch(2L))
        fresh(batch(3L))
        trace += "before-delivery:${reader.isInFlight}"
        scheduler.runNext(0L)
        trace += "done:${reader.isInFlight}"
        assertEquals(listOf("first:true", "timeout:65000", "after-timeout:false",
            "after-late:false", "before-delivery:true", "result:2", "done:false"), trace)
    }

    private fun coordinator(
        scheduler: SharedMessageReadScheduler = SharedMessageReadScheduler(),
        port: SharedTestMessagePort,
        inspect: () -> ChatPageSnapshot?,
        allowed: () -> Boolean = { true },
        current: (ChatPageSnapshot, ChatMessageBatch, ChatPageSnapshot) -> Boolean = { _, _, _ -> true },
        shouldDrain: () -> Boolean = { true },
        onResult: (ChatPageSnapshot, ChatMessageBatch, ChatPageSnapshot) -> Unit = { _, _, _ -> },
        onTimeout: (Long) -> Unit = {},
        onFailure: () -> Unit = {},
        onRejected: () -> Boolean = { false }
    ) = ChatMessageReadCoordinator(
        scheduler = scheduler,
        messagePort = port,
        isReadRequestAllowed = allowed,
        inspectActivePage = inspect,
        isResultCurrent = current,
        shouldDrainPendingSnapshot = shouldDrain,
        onValidatedResult = onResult,
        onTimeout = onTimeout,
        onAdapterFailure = onFailure,
        onRejectedResult = onRejected
    )

    private fun snapshot(activity: String) = ChatPageSnapshot(
        packageName = "com.immomo.momo",
        activityClass = activity,
        pageKind = ChatPageKind.UNKNOWN,
        scannedNodeCount = 0,
        editableInputCount = 0,
        messageListCount = 0,
        sendActionCount = 0,
        messageRelatedViewIdCount = 0,
        hasChatTab = false,
        messageListTarget = null,
        inputFieldTarget = null
    )

    private fun batch(capturedAt: Long = 10L) = ChatMessageBatch(
        status = MessageReadStatus.EMPTY_CONFIRMED,
        windowSessionKey = null,
        messages = emptyList(),
        scannedRowCount = 0,
        candidateRowCount = 0,
        truncated = false,
        capturedAtMillis = capturedAt
    )



}

internal class SharedMessageReadScheduler : TaskScheduler {
    private data class Entry(
        val delayMillis: Long,
        val callback: () -> Unit,
        var cancelled: Boolean = false
    )

    private val entries = mutableListOf<Entry>()

    override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask {
        val entry = Entry(delayMillis, task)
        entries += entry
        return ScheduledTask { entry.cancelled = true }
    }

    fun pendingDelays(): List<Long> = entries.filterNot { it.cancelled }.map { it.delayMillis }

    fun runCancelled(delayMillis: Long) {
        val entry = entries.firstOrNull { it.cancelled && it.delayMillis == delayMillis }
            ?: error("No cancelled scheduled task with delay=$delayMillis")
        entry.callback()
    }

    fun runNext(delayMillis: Long) {
        val entry = entries.firstOrNull { !it.cancelled && it.delayMillis == delayMillis }
            ?: error("No pending scheduled task with delay=$delayMillis; pending=${pendingDelays()}")
        entry.cancelled = true
        entry.callback()
    }
}
