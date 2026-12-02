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
        preload.prepare(identity, "title")
        assertSame(prepared, preload.consume(identity, "title"))
        assertEquals(1, reads)
        assertSame(fallback, preload.consume(identity, "title"))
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
        preload.prepare(identity, null)
        assertNull(preload.consume(null, null))
        assertEquals(1, reads)
        assertSame(fallback, preload.consume(identity, null))
        preload.prepare(identity, null)
        preload.clear()
        assertSame(fallback, preload.consume(identity, null))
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
        one.prepare(identity, null)
        assertNull(two.consume(identity, null))
        assertSame(prepared, one.consume(identity, null))
        assertTrue(log.single().contains("CONTACT_HISTORY_READ_FAILED"))
        assertTrue(log.none { it.contains("private error detail") })
    }

    @Test(expected = IllegalStateException::class)
    fun preloadFailureRetainsExistingPropagationSemantics() {
        val preload = ContactHistoryResolver.DraftHistoryPreload(
            { _, _ -> throw IllegalStateException("read failed") }, {}
        )
        preload.clear()
        preload.prepare(identity, null)
    }
}

/** An abandoned OCR preload must never become another verified contact's AI history. */
class R09dDraftHistoryIsolationTest {
    private fun identity(id: String) =
        ContactRowIdentity("snapshot", "temporary", id, ContactIdentityConfidence.PLATFORM_ID_VERIFIED)
    private fun history(id: String) =
        VerifiedDraftHistory("", id, "momo-direct-$id", emptyList(), "LOCAL_PLATFORM_CONTACT")





    @Test
    fun matchingVerifiedContactRetainsSingleUsePreloadSemantics() {
        val a = identity("contact-a")
        val prepared = history("contact-a")
        val fallback = history("contact-a")
        var reads = 0
        val preload = ContactHistoryResolver.DraftHistoryPreload(
            { _, _ -> if (++reads == 1) prepared else fallback }, {}
        )
        preload.prepare(a, "title")
        assertSame(prepared, preload.consume(a, "title"))
        assertEquals(1, reads)
        assertSame(fallback, preload.consume(a, "title"))
        assertEquals(2, reads)
    }
}
