package com.freedom.features.aireply
import com.freedom.features.aireply.receivedgreetings.ReceivedGreetingsTaskController
import com.freedom.features.aireply.receivedgreetings.ReceivedGreetingsTaskFlowController
import com.freedom.features.aireply.receivedgreetings.ports.MomoSayHiTraversalCheckpointRecord
import com.freedom.features.aireply.receivedgreetings.ports.MomoSayHiTraversalCheckpointRepository

import com.freedom.features.aireply.integration.paired.AiReplyTaskOwnership
import com.freedom.features.aireply.shared.task.AiReplyTaskYieldReason
import com.freedom.features.aireply.integration.paired.AiReplyTaskSliceQuota
import com.freedom.features.aireply.privatemessages.recovery.ChatDetailRecoveryRouteAdapter
import com.freedom.features.aireply.receivedgreetings.recovery.ReceivedGreetingsRecoveryRouteAdapter
import com.freedom.features.aireply.shared.recovery.PageRecoveryVerificationGate

import com.freedom.features.aireply.shared.read.*
import com.freedom.features.aireply.shared.reply.*
import com.freedom.core.runtime.PageObservationCoordinator
import com.freedom.features.aireply.shared.session.*

import com.freedom.features.aireply.receivedgreetings.GreetingReplySource
import com.freedom.features.aireply.receivedgreetings.toReplySourceEvidence

import com.freedom.features.aireply.domain.message.OcrContentKind
import com.freedom.features.aireply.domain.message.OcrContentRect
import com.freedom.features.aireply.domain.message.OcrContentToken
import com.freedom.features.aireply.domain.message.OcrTokenStatus
import com.freedom.features.aireply.domain.message.OcrTokenSource
import com.freedom.features.aireply.domain.message.OcrTextProjection
import com.freedom.features.aireply.domain.message.OcrTextProjectionStatus
import com.freedom.features.aireply.ai.SharedDecisionTestProvider

import com.freedom.core.logging.RunDiagnosticInput
import com.freedom.core.accessibility.api.NodePath
import com.freedom.core.accessibility.api.NodeTarget
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.api.WindowRef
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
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
import com.freedom.features.aireply.receivedgreetings.ports.ReceivedGreetingsPagePort
import com.freedom.features.aireply.createTestReceivedGreetingsTaskIntegration
import com.freedom.features.aireply.ports.ChatRegionSnapshot
import com.freedom.features.aireply.ports.ChatSessionManagementPort
import com.freedom.features.aireply.ports.ContactIdentityCaptureOutcome
import com.freedom.features.aireply.ports.ContactIdentityCaptureRequestResult
import com.freedom.features.aireply.ports.MessageWorkAreaNavigationOutcome
import com.freedom.features.aireply.ports.ObservedPrivateChatIdentityTarget
import com.freedom.features.aireply.ports.PrivateMessagesTraversalCheckpoint
import com.freedom.features.aireply.ports.PrivateMessagesTraversalCheckpointRepository
import com.freedom.features.aireply.receivedgreetings.ports.ReceivedGreetingsBackResult
import com.freedom.features.aireply.receivedgreetings.ports.ReceivedGreetingsPageArrivalStatus
import com.freedom.features.aireply.receivedgreetings.ports.ReceivedGreetingsTraversalStatus
import com.freedom.features.aireply.ports.SessionListNavigationTarget
import com.freedom.features.conversation.domain.contact.ContactIdentityConfidence
import com.freedom.features.conversation.domain.contact.ContactRowIdentity
import com.freedom.features.recovery.RecoveryScheduleRepository
import com.freedom.features.recovery.UnifiedRecoveryTransactionManager
import com.freedom.gesture.api.GestureApi
import org.junit.Assert.assertNull
import com.freedom.features.aireply.application.message.ChatMessageCandidate
import com.freedom.features.aireply.application.message.ChatMessageParser
import com.freedom.features.aireply.domain.message.ChatMessageIdentity
import com.freedom.features.aireply.domain.message.ChatMessageObservationIndex
import org.junit.Assert.assertNotEquals
import com.freedom.features.aireply.ai.VerifiedDraftHistory
import org.junit.Assert.assertSame
import com.freedom.features.conversation.domain.contact.*
import com.freedom.core.accessibility.api.*
import com.freedom.core.runtime.*
import com.freedom.features.aireply.domain.message.*
import com.freedom.features.aireply.ports.*
import com.freedom.features.aireply.policy.AiReplyPolicyRegistry
import com.freedom.features.aireply.policy.PolicyRegistry
import org.junit.Assert.*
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
import com.freedom.features.aireply.domain.contact.ContactMessageLedgerEntry
import com.freedom.features.aireply.domain.contact.ContactMessageLedgerRepository
import com.freedom.features.aireply.domain.contact.ContactFollowUpStep
import com.freedom.core.accessibility.api.GlobalActionEvidence
import com.freedom.core.accessibility.api.ActionDispatchFact
import org.junit.Assert.assertNotNull

/** The single primary business entry for the private-message closure. */

class PrivateMessagesGoldenClosureTest {
    @Test
    fun greetingSourceUsesTheFrozenHashBeforeEnteringTheSharedReplyOwner() {
        assertEquals("926e990ca6319270556edf8a1dba8c35d98f85cd35de626bf8f520975cf2747f",
            GreetingReplySource("greeting-row-hash", "greeting-platform-contact")
                .toReplySourceEvidence()?.sourceHash)
        assertNull(GreetingReplySource("", "contact").toReplySourceEvidence())
        assertNull(GreetingReplySource("row", " ").toReplySourceEvidence())
    }

    @Test
    fun m01e2RecoveredCardOnlyDetailSearchesBeforeIdentityAndNeverAdmitsBusiness() {
        GoldenRuntimeFailureInjections.m01e2RecoveredCardOnlyDetailSearchesBeforeIdentityAndNeverAdmitsBusiness(::cardOnlySearchBatch, searchListBounds)
        GoldenRuntimeFailureInjections.m01e2RecoveredCardOnlyDetailSearchesBeforeIdentityAndNeverAdmitsBusiness(
            ::cardOnlySearchBatch, searchListBounds, composerMissing = true)
    }

    private fun routingPage(
        semanticPage: String,
        packageName: String = "com.immomo.momo",
        adapterFingerprint: String? = null
    ) = PageFingerprint(
        packageName = packageName,
        activityClass = "com.immomo.momo.ui.ChatActivity",
        semanticPage = semanticPage,
        adapterFingerprint = adapterFingerprint
    )


    @Test
    fun unknownAndForeignPagesDoNotMatchARegisteredBusinessRoute() {
        val router = PageFingerprintRouter()
        router.register(PageFingerprintRoute("MESSAGE_LIST") {
            it.packageName == "com.immomo.momo" &&
                it.semanticPage == "CHAT_LIST" &&
                it.adapterFingerprint?.startsWith("list|") == true
        })

        assertNull(router.match(routingPage("UNKNOWN", adapterFingerprint = "list|rows=3")))
        assertNull(router.match(routingPage("CHAT_LIST", "another.application", "list|rows=3")))
        assertNull(router.match(routingPage("CHAT_LIST")))
        assertEquals("MESSAGE_LIST", router.match(routingPage("CHAT_LIST", adapterFingerprint = "list|rows=3")))
        assertEquals(setOf("MESSAGE_LIST"), router.registeredRouteIds())
    }

    @Test
    fun unifiedRecoveryRegistryScopesOverlappingLegacyMatchersByTask() {
        val scheduler = object : TaskScheduler {
            override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask =
                object : ScheduledTask { override fun cancel() = Unit }
        }
        val coordinator = PageObservationCoordinator(scheduler)
        var checkpointWrites = 0
        val greetings = object : PageRecoveryRouteAdapter {
            override val routeId = "AI_REPLY_RECEIVED_GREETINGS"
            override val taskId = "AI_REPLY_RECEIVED_GREETINGS"
            override fun matches(fingerprint: PageFingerprint) =
                !fingerprint.adapterFingerprint.isNullOrBlank()
            override fun saveCheckpoint() { checkpointWrites++ }
        }
        val browse = object : PageRecoveryRouteAdapter {
            override val routeId = "account-browse.dynamic-feed"
            override val taskId = "ACCOUNT_BROWSE"
            override fun matches(fingerprint: PageFingerprint) =
                fingerprint.semanticPage == "DYNAMIC_FEED" &&
                    !fingerprint.adapterFingerprint.isNullOrBlank()
            override fun saveCheckpoint() { checkpointWrites++ }
        }
        coordinator.registerRecoveryAdapter(greetings)
        coordinator.registerRecoveryAdapter(browse)
        val fingerprint = routingPage("DYNAMIC_FEED", adapterFingerprint = "fresh-feed")

        assertEquals("account-browse.dynamic-feed",
            coordinator.matchRecoveryAdapter(fingerprint, setOf("ACCOUNT_BROWSE"))?.routeId)
        assertEquals("AI_REPLY_RECEIVED_GREETINGS",
            coordinator.matchRecoveryAdapter(fingerprint, setOf("AI_REPLY_RECEIVED_GREETINGS"))?.routeId)
        assertNull(coordinator.matchRecoveryAdapter(fingerprint, emptySet()))
        assertNull(coordinator.matchRecoveryAdapter(fingerprint, setOf("UNKNOWN_TASK")))
        assertEquals("ACCOUNT_BROWSE",
            coordinator.recoveryAdapterForRoute("account-browse.dynamic-feed")?.taskId)
        assertEquals("account-browse.dynamic-feed",
            coordinator.primaryRecoveryAdapterForTask("ACCOUNT_BROWSE")?.routeId)
        assertEquals(0, checkpointWrites)
    }

    @Test
    fun taskScopedRecoveryRoutesNeverLeakIntoLegacyUnscopedFingerprintRouter() {
        val scheduler = object : TaskScheduler {
            override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask =
                ScheduledTask { }
        }
        val observation = PageObservationCoordinator(scheduler)
        var checkpointWrites = 0
        val route = object : PageRecoveryRouteAdapter {
            override val routeId = "ACCOUNT_BROWSE"
            override val taskId = "ACCOUNT_BROWSE"
            override fun matches(fingerprint: PageFingerprint): Boolean = true
            override fun saveCheckpoint() { checkpointWrites++ }
        }
        observation.registerRecoveryAdapter(route)
        val candidate = routingPage("DYNAMIC_FEED", adapterFingerprint = "fresh-feed")
        // The old unrestricted route table may no longer match a business recovery route.
        assertNull(observation.matchFingerprint(candidate))
        assertTrue(observation.registeredFingerprintRouteIds().isEmpty())
        assertEquals(route,
            observation.matchRecoveryAdapter(candidate, setOf("ACCOUNT_BROWSE")))
        assertNull(observation.matchRecoveryAdapter(candidate, setOf("AI_REPLY_PRIVATE_MESSAGES")))
        assertThrows(IllegalStateException::class.java) {
            observation.registerFingerprintRoute(PageFingerprintRoute("ACCOUNT_BROWSE") { true })
        }
        observation.unregisterFingerprintRoute("ACCOUNT_BROWSE")
        assertEquals(route, observation.recoveryAdapterForRoute("ACCOUNT_BROWSE"))
        assertEquals(0, checkpointWrites)
        observation.unregisterRecoveryAdapter("ACCOUNT_BROWSE")
        assertNull(observation.recoveryAdapterForRoute("ACCOUNT_BROWSE"))
    }


    @Test
    fun capturedCardOnlyViewportAndConfirmedEmptyViewportPermitSearch() {
        val batch = cardOnlySearchBatch()
        assertTrue(PrivateDetailMessageSearchPolicy.hasNoVisibleMessage(batch))
        assertTrue(PrivateDetailMessageSearchPolicy.hasNoVisibleMessage(batch.copy(
            status = MessageReadStatus.EMPTY_CONFIRMED, scannedRowCount = 0, rowClassifications = emptyList())))
    }

    @Test
    fun capturedPostScrollTextSlotsStopSearchEvenBeforeOcr() {
        // page_012.json: real text rows 0 and 1 were exposed only after manual scrolling.
        val raw = listOf(ScreenRect(0, 293, 720, 431), ScreenRect(0, 431, 720, 551))
        val before = cardOnlySearchBatch()
        val real = raw.mapIndexed { index, bounds ->
            ChatMessageRowClassification(index, bounds, ChatMessageRowKind.CHAT_MESSAGE,
                ChatMessageRowReason.FORMAL_MESSAGE_BODY)
        }
        val after = before.copy(rowClassifications = real + before.rowClassifications.drop(1).map {
            it.copy(rowIndex = it.rowIndex + 1)
        }, scannedRowCount = 5)
        assertFalse(PrivateDetailMessageSearchPolicy.hasNoVisibleMessage(after))
        assertFalse(PrivateDetailMessageSearchPolicy.hasNoVisibleMessage(before.copy(
            ocrTargets = listOf(ChatMessageOcrTarget(0, raw[0], ScreenRect(140, 349, 405, 392),
                null, ScreenRect(24, 320, 96, 392))))))
        assertFalse(PrivateDetailMessageSearchPolicy.hasNoVisibleMessage(before.copy(
            unexposedMessageTextViewCount = 1)))
        assertFalse(PrivateDetailMessageSearchPolicy.hasNoVisibleMessage(before.copy(
            candidateRowCount = 1)))
    }

    @Test
    fun readFailureIsNotProofOfAbsentMessages() {
        val value = cardOnlySearchBatch()
        val row = value.rowClassifications.first()
        for (reason in listOf(ChatMessageRowReason.INCOMPLETE_STRUCTURE, ChatMessageRowReason.ROW_UNAVAILABLE,
            ChatMessageRowReason.ROW_NOT_VISIBLE)) {
            assertFalse(PrivateDetailMessageSearchPolicy.hasNoVisibleMessage(value.copy(
                rowClassifications = listOf(row.copy(kind = ChatMessageRowKind.UNKNOWN, reason = reason)) +
                    value.rowClassifications.drop(1))))
        }
        // Current contract: an unresolved structural row may trigger only a bounded read-only search.
        // Incomplete/hidden rows and failed or stale reads still cannot prove absence.
        assertTrue(PrivateDetailMessageSearchPolicy.hasNoVisibleMessage(value.copy(
            rowClassifications = listOf(row.copy(kind = ChatMessageRowKind.UNKNOWN,
                reason = ChatMessageRowReason.UNRECOGNIZED_STRUCTURE)) + value.rowClassifications.drop(1))))
        for (batch in listOf(value.copy(truncated = true), value.copy(coordinateSpaceReliable = false),
            value.copy(windowSessionKey = null), value.copy(coordinateListBounds = null),
            value.copy(rowClassifications = value.rowClassifications.dropLast(1)),
            value.copy(rowClassifications = value.rowClassifications.dropLast(1) + row),
            value.copy(status = MessageReadStatus.READ_FAILED), value.copy(status = MessageReadStatus.WINDOW_STALE),
            value.copy(ocrAttempted = true), value.copy(ocrAdmissionDeferred = true))) {
            assertFalse(PrivateDetailMessageSearchPolicy.hasNoVisibleMessage(batch))
        }
    }

    @Test
    fun swipeRegionMustBeUsableAndInsideFreshMessageList() {
        val list = searchListBounds
        assertTrue(PrivateDetailMessageSearchPolicy.isSafeViewport(list, list))
        assertTrue(PrivateDetailMessageSearchPolicy.isSafeViewport(ScreenRect(0, 400, 720, 1200), list))
        assertFalse(PrivateDetailMessageSearchPolicy.isSafeViewport(ScreenRect(0, 200, 720, 1200), list))
        assertFalse(PrivateDetailMessageSearchPolicy.isSafeViewport(ScreenRect(0, 400, 720, 1400), list))
        assertFalse(PrivateDetailMessageSearchPolicy.isSafeViewport(ScreenRect(0, 400, 200, 1200), list))
        assertFalse(PrivateDetailMessageSearchPolicy.isSafeViewport(ScreenRect(0, 400, 720, 500), list))
    }

    @Test
    fun quotaSlicesRetainReceiptDeduplicationAndReadyReturnProof() {
        val owner = AiReplyTaskOwnership()
        owner.retainPrivateQuotaReceipt("private-a", "contact-a")
        owner.markPrivateQuotaReturnReady("different")
        assertFalse(owner.privateQuotaReturnReady)
        owner.markPrivateQuotaReturnReady("private-a")
        owner.retainPrivateQuotaReceipt("different", "other-contact")
        owner.discardUnreadyPrivateQuotaReceipt()
        assertTrue(owner.privateQuotaReturnReady)
        assertEquals("private-a", owner.pendingPrivateQuotaReceipt)
        assertEquals("contact-a", owner.pendingPrivateQuotaParticipantKey)
        assertTrue(owner.recordPrivateSliceReceipt("private-a", "contact-a"))
        assertFalse(owner.recordPrivateSliceReceipt("private-a", "contact-b"))
        assertFalse(owner.recordPrivateSliceReceipt("private-b", "contact-a"))
        assertTrue(owner.recordPrivateSliceReceipt("private-c", "contact-b"))
        assertTrue(owner.privateSliceReached)
        assertEquals(2, owner.privateSliceCompleted)
        assertEquals(0, owner.greetingSliceCompleted)
        assertEquals(2, owner.completePrivateHandoff(AiReplyTaskYieldReason.SAFE_SESSION_BOUNDARY))
        assertTrue(owner.recordGreetingSliceReceipt("greeting-a"))
        assertTrue(owner.recordGreetingSliceReceipt("greeting-b"))
        assertTrue(owner.greetingSliceReached)
        assertEquals(2, owner.finishGreetingSliceTransfer())
        assertFalse(owner.recordPrivateSliceReceipt("private-a", "contact-a"))
        assertFalse(owner.recordGreetingSliceReceipt("greeting-a"))
        assertTrue(owner.recordPrivateSliceReceipt("private-d", "contact-a"))
        assertTrue(owner.recordPrivateSliceReceipt("private-e", "contact-b"))
        assertTrue(owner.privateSliceReached)
        owner.resetPairedRun()
        assertEquals(0, owner.privateSliceCompleted)
        assertEquals(0, owner.greetingSliceCompleted)
        assertNull(owner.pendingPrivateQuotaReceipt)
        assertTrue(owner.recordPrivateSliceReceipt("private-a", "contact-a"))
    }

    @Test
    fun pairedTaskOwnerCommitsQuotaHandoffsAndWakeTransitions() {
        val owner = AiReplyTaskOwnership()
        assertTrue(owner.recordPrivateSliceReceipt("private-a", "contact-a"))
        assertFalse(owner.recordPrivateSliceReceipt("private-a", "contact-b"))
        assertTrue(owner.recordPrivateSliceReceipt("private-b", "contact-b"))
        assertTrue(owner.privateSliceReached)
        assertEquals(2, owner.completePrivateHandoff(AiReplyTaskYieldReason.DEFERRED_WORK))
        assertEquals(AiReplyTaskYieldReason.DEFERRED_WORK, owner.privateToGreetingsHandoff)
        assertTrue(owner.privateRelocationRetryOwed)
        assertEquals(0, owner.privateSliceCompleted)
        owner.markPrivateRelocationRetryCompleted()
        assertFalse(owner.privateRelocationRetryOwed)

        assertTrue(owner.recordGreetingSliceReceipt("greeting-a"))
        assertEquals(1, owner.finishGreetingSliceTransfer())
        assertNull(owner.privateToGreetingsHandoff)
        assertEquals(0, owner.greetingSliceCompleted)

        val staleWake = owner.requestPairWake(AiReplyTaskOwnership.PairWakeMode.REFRESH_PRIVATE, due = false)
        owner.clearPairWake()
        val currentWake = owner.requestPairWake(AiReplyTaskOwnership.PairWakeMode.RESUME_PRIVATE, due = false)
        assertNull(owner.markPairWakeDue(staleWake))
        assertFalse(currentWake.due)
        assertEquals(currentWake, owner.deferPairWakeObservation())
        assertTrue(currentWake.due)
        assertEquals(1, currentWake.retryAttempt)
        assertEquals(AiReplyTaskYieldReason.DEFERRED_WORK, owner.completeGreetingsTakeoverFromPairWake())
        assertNull(owner.pairWake)
        assertEquals(AiReplyTaskYieldReason.DEFERRED_WORK, owner.privateToGreetingsHandoff)
    }

    @Test
    fun readsConfirmsCountsReturnsAndContinuesToNextPrivateUser() {
        // Production observation/return and follow-up contracts; platform/model outcomes are fixture inputs.
        AiReplyObservationRuntimeTest()
            .r04cObservedVisitPersistsExactRequestBeforeSharedDraftAndConfirmation()
        AiReplyObservationRuntimeTest()
            .m04dObservedPrivateFollowUpsFinishInOrderBeforeTraversalCompletion()
        GoldenRuntimeFailureInjections.verifySameWindowPartialDetailIsNotConfirmed()
        GoldenRuntimeFailureInjections.verifyDiagnosticEvidenceOverflowDoesNotBlockPrivateDetail()
        GoldenRuntimeFailureInjections.verifyDiagnosticEvidenceOverflowDoesNotBlockPrivateDetail(composerMissing = true)
        GoldenRuntimeFailureInjections.verifyOwnedPrivateIdentityNavigationRetainsOriginalVisit()
        GoldenRuntimeFailureInjections.verifyPrivateBoundDetailRecoveryIgnoresReasonSpelling()
        GoldenRuntimeFailureInjections.verifyUnboundPrivateRecoveryVetoesFinalWrites()
        GoldenRuntimeFailureInjections.verifyDraftChunkRecovery(PrivateMessagesTaskController.TASK_ID)
        GoldenRuntimeFailureInjections.verifyLateOcrCannotCloseFreshRead()
        GoldenRuntimeFailureInjections.verifyPrivateOcrFailureDoesNotReturnOrCount()
        GoldenRuntimeFailureInjections.verifyPrivateOcrExternalInterferenceDoesNotReturnOrCount(unknownContent = true)
        GoldenRuntimeFailureInjections.verifyPrivateOcrExternalInterferenceDoesNotReturnOrCount(unreadableMixed = true)
        GoldenRuntimeFailureInjections.verifyPrivateOcrExternalInterferenceDoesNotReturnOrCount(
            unreadableMixed = true, asyncReturn = true)
        GoldenRuntimeFailureInjections.verifyVerifiedGreetingInboxReturnCanTransferPrivateLease()
        GoldenRuntimeFailureInjections.verifySharedChatWindowAndIdentityEvidence()
        GoldenRuntimeFailureInjections.verifySharedSendEvidenceProjectionAndStateClassification()
        GoldenRuntimeFailureInjections.verifyPositiveMessageSequenceAndMixedEvidence()
        GoldenRuntimeFailureInjections.verifyRecognizedTextBearingGlyphProjectionAtModelBoundary()
        GoldenRuntimeFailureInjections.verifyUnknownPayloadCannotProveVisualDeferral()
        GoldenRuntimeFailureInjections.verifyUnreadableOcrRequiresThreeFreshExactCrops()
        GoldenRuntimeFailureInjections.verifyDraftSegmentationBoundaries()
        GoldenRuntimeFailureInjections.verifyColdCheckpointRecoveryRestartsPendingStartupProof()
        GoldenRuntimeFailureInjections.verifyColdCheckpointRecoveryRestartsPendingStartupProof(historicalUnreadFault = "LEGACY_UNKNOWN")
        GoldenRuntimeFailureInjections.verifyColdCheckpointRecoveryRestartsPendingStartupProof(historicalUnreadFault = "NAMED_UNKNOWN")
        GoldenRuntimeFailureInjections.verifyColdCheckpointRecoveryRestartsPendingStartupProof(
            historicalUnreadFault = "LEGACY_UNKNOWN", resumeInterruptedRun = true)
        GoldenRuntimeFailureInjections.verifyColdCheckpointRecoveryRestartsPendingStartupProof(failTapMemorySave = true)
        GoldenRuntimeFailureInjections.verifyColdCheckpointRecoveryRestartsPendingStartupProof("LOST_CONTINUATION")
        GoldenRuntimeFailureInjections.verifyColdCheckpointRecoveryRestartsPendingStartupProof("UNSTABLE_PROOF")
        GoldenRuntimeFailureInjections.verifyColdCheckpointRecoveryRestartsPendingStartupProof(confirmedReturnPending = true)
        GoldenRuntimeFailureInjections.verifyRetryablePrivateIdentityNavigationRetainsOriginalVisit()
        GoldenRuntimeFailureInjections.verifyPrivateBoundHistoricalDetailRecovery()
        GoldenRuntimeFailureInjections.verifyPrivateBoundHistoricalDetailRecovery(historicalRead = true)
        GoldenRuntimeFailureInjections.verifyPrivateBoundHistoricalDetailRecovery(historicalRead = true, historicalLinkAvailable = true)
        GoldenRuntimeFailureInjections.verifyPrivateBoundHistoricalDetailRecovery(historicalRead = true, historicalLinkAvailable = true, settledReturn = true)
        GoldenRuntimeFailureInjections.verifyPrivateBoundHistoricalDetailRecovery(historicalRead = true, historicalLinkAvailable = true, realSegmentContinuation = true)
        GoldenRuntimeFailureInjections.verifyDraftChunkAndDurableSegmentRecovery(PrivateMessagesTaskController.TASK_ID)
        GoldenRuntimeFailureInjections.verifyPrivateOcrExternalInterferenceDoesNotReturnOrCount(externalInterference = true)
        GoldenRuntimeFailureInjections.verifyPrivateOcrExternalInterferenceDoesNotReturnOrCount(externalInterference = true, stopDuringRecovery = true)
        GoldenRuntimeFailureInjections.verifyNormalPairResumeDoesNotCreateUnknownRecovery(snapshot(candidate(0, "handoff", ChatUnreadStatus.READ)))
        verifyPrivateCheckpointContextAndLedgerContracts()
        verifyHistoricalMemoryCompensation()
        verifyInterruptedTapAndTerminalReturnMemory()
        verifyNewRunAndLiveUnreadRecoveryIsolation()
        verifySharedHandoffDestinationEvidence(snapshot(candidate(0, "handoff", ChatUnreadStatus.READ)))
    }

    /** Independent component contracts; not a fabricated single send/return trace. */
    private fun verifyPrivateCheckpointContextAndLedgerContracts() {
        val confirmedReceipt = "confirmed-text-send-1"
        val completed = candidate(0, "completed", ChatUnreadStatus.READ)
        val next = candidate(1, "next", ChatUnreadStatus.UNREAD)
        val snapshot = snapshot(completed, next)
        val executor = PrivateMessagesTraversalTaskExecutor().apply {
            phase = SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP
            lockedUnreadSetFinalized = true
            initialUnreadGateSwipeCompleted = true
            lockedUnreadSessionKeys += setOf(key(completed), key(next))
            attemptedSessionKeys += key(completed)
            prepareConfirmedSendReturnCheckpoint(runGeneration = checkpointRunGeneration, sendConfirmationId = confirmedReceipt, observedVisit = true, currentSessionKey = null)
            recordVerifiedViewport(snapshot)
        }
        val restored = PrivateMessagesTraversalTaskExecutor().apply { restore(executor.checkpoint()) }
        assertTrue(restored.isRestoredViewportCompatible(snapshot))
        assertTrue(restored.hasRestoredViewportContinuity(snapshot))
        val restoredResult = restored.evaluateListSnapshot(snapshot, false, 2)
        assertEquals(null, restoredResult.unreadAdmissionDecision)
        assertEquals(SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP, restored.phase)
        assertEquals(setOf(key(completed)), restored.attemptedSessionKeys)
        assertEquals(confirmedReceipt, restored.checkpointLastSuccessfulTaskId)
        assertFalse(restored.scanContinuityRecoveryPending)
        assertEquals("next", restored.evaluateListSnapshot(snapshot, false, 2).nextCandidate?.nameText)

        // The reply context is built from the same observed incoming message that begins this
        // visit. Counting is then driven by a confirmed send and its confirmed media follow-up.
        val incoming = ChatMessage(
            id = "incoming-message-1",
            direction = ChatMessageDirection.INCOMING,
            type = ChatMessageType.TEXT,
            content = "今晚有空吗",
            // Geometry is intentionally empty: this closure proves message/context outcomes,
            // not a device layout or tap position.
            bounds = ScreenRect(0, 0, 0, 0),
            directionEvidence = DirectionEvidence.LAYOUT_ID_AND_HIERARCHY,
            contentQuality = MessageContentQuality.VERIFIED
        )
        val batch = ChatMessageBatch(
            status = MessageReadStatus.SUCCESS,
            windowSessionKey = "active-private-chat",
            messages = listOf(incoming),
            scannedRowCount = 1,
            candidateRowCount = 1,
            truncated = false,
            capturedAtMillis = 1L,
            completeTailRowBounds = incoming.bounds
        )
        val draftContext = requireNotNull(VisibleDraftContext.build(batch))
        assertTrue(draftContext.hasVerifiedIncoming)
        assertEquals("今晚有空吗", draftContext.messages.single().content)

        // A message-shaped but unresolved visible row may trigger only the one bounded
        // older-message search. It cannot become model input or authorize a draft/send.
        val unresolvedVisibleRow = ChatMessageBatch(
            status = MessageReadStatus.MESSAGE_ROWS_UNRECOGNIZED,
            windowSessionKey = "active-private-chat",
            messages = emptyList(),
            scannedRowCount = 1,
            candidateRowCount = 0,
            truncated = false,
            capturedAtMillis = 2L,
            coordinateListBounds = ScreenRect(0, 200, 720, 1400),
            rowClassifications = listOf(ChatMessageRowClassification(
                rowIndex = 0,
                rowBounds = ScreenRect(0, 400, 720, 600),
                kind = ChatMessageRowKind.UNKNOWN,
                reason = ChatMessageRowReason.UNRECOGNIZED_STRUCTURE
            ))
        )
        assertTrue(PrivateDetailMessageSearchPolicy.hasNoVisibleMessage(unresolvedVisibleRow))
        assertFalse(VisibleDraftContext.build(unresolvedVisibleRow) != null)
        assertFalse(PrivateDetailMessageSearchPolicy.hasNoVisibleMessage(unresolvedVisibleRow.copy(
            rowClassifications = listOf(unresolvedVisibleRow.rowClassifications.single().copy(
                reason = ChatMessageRowReason.INCOMPLETE_STRUCTURE
            ))
        )))

        val mediaRepository = InMemoryContactMessageLedgerRepository()
        val contactLedger = ContactMessageLedger(mediaRepository)
        assertEquals(0, contactLedger.successfulSendCount("contact-completed"))
        assertEquals(ContactSendRecordStatus.INVALID_INPUT,
            contactLedger.recordSuccessfulSend("contact-completed", null, imageThreshold = 1).status)
        assertEquals(0, contactLedger.successfulSendCount("contact-completed"))
        val send = contactLedger.recordSuccessfulSend(
            contactIdentityKey = "contact-completed",
            sendConfirmationId = confirmedReceipt,
            imageThreshold = 1
        )
        assertEquals(ContactSendRecordStatus.RECORDED, send.status)
        assertEquals(1, contactLedger.successfulSendCount("contact-completed"))
        val replayedSend = contactLedger.recordSuccessfulSend(
            contactIdentityKey = "contact-completed",
            sendConfirmationId = confirmedReceipt,
            imageThreshold = 1
        )
        assertEquals(ContactSendRecordStatus.DUPLICATE, replayedSend.status)
        assertEquals(1, replayedSend.count)
        assertEquals(1, contactLedger.successfulSendCount("contact-completed"))
        assertEquals(ContactPendingRecoveryAction.SEND_IMAGE,
            contactLedger.pendingRecoveryAction("contact-completed"))
        val mediaCheckpoint = requireNotNull(contactLedger.followUpCheckpoint("contact-completed"))
        assertFalse(contactLedger.confirmInterceptionEnabled("contact-completed", mediaCheckpoint))
        assertFalse(contactLedger.confirmImageSent("contact-completed", mediaCheckpoint.copy(revision = 1)))
        assertFalse(contactLedger.confirmImageSent("other-contact", mediaCheckpoint))
        assertEquals(ContactImageSendStatus.PENDING_SEND,
            mediaRepository.loadAll().single().imageStatus)
        assertEquals(ContactPendingRecoveryAction.SEND_IMAGE,
            contactLedger.pendingRecoveryAction("contact-completed"))
        assertTrue(contactLedger.confirmImageSent("contact-completed", mediaCheckpoint))
        assertEquals(ContactImageSendStatus.SENT_CONFIRMED,
            mediaRepository.loadAll().single().imageStatus)
        assertEquals(ContactInterceptionStatus.NOT_DUE,
            mediaRepository.loadAll().single().interceptionStatus)
        assertEquals(ContactPendingRecoveryAction.NONE,
            contactLedger.pendingRecoveryAction("contact-completed"))
        assertFalse(contactLedger.confirmInterceptionEnabled("contact-completed",
            contactLedger.followUpCheckpoint("contact-completed")))

        // The shared ledger boundary also remains protected at the two-send threshold:
        // duplicate receipts do not advance it, and restart does not lose the follow-up.
        val thresholdRepository = InMemoryContactMessageLedgerRepository()
        var thresholdLedger = ContactMessageLedger(thresholdRepository)
        assertEquals(ContactSendRecordStatus.RECORDED,
            thresholdLedger.recordSuccessfulSend("threshold-contact", "one", imageThreshold = 2).status)
        assertEquals(ContactSendRecordStatus.DUPLICATE,
            thresholdLedger.recordSuccessfulSend("threshold-contact", "one", imageThreshold = 2).status)
        assertEquals(ContactSendRecordStatus.RECORDED,
            thresholdLedger.recordSuccessfulSend("threshold-contact", "two", imageThreshold = 2).status)
        val thresholdCheckpoint = requireNotNull(thresholdLedger.followUpCheckpoint("threshold-contact"))
        assertFalse(thresholdLedger.confirmInterceptionEnabled("threshold-contact", thresholdCheckpoint))
        thresholdLedger = ContactMessageLedger(thresholdRepository)
        val resumedThresholdCheckpoint = requireNotNull(thresholdLedger.followUpCheckpoint("threshold-contact"))
        assertEquals(thresholdCheckpoint, resumedThresholdCheckpoint)
        assertFalse(thresholdLedger.confirmInterceptionEnabled("threshold-contact", resumedThresholdCheckpoint))
        assertFalse(thresholdLedger.confirmImageSent("wrong-contact", resumedThresholdCheckpoint))
        assertTrue(thresholdLedger.confirmImageSent("threshold-contact", resumedThresholdCheckpoint))
        thresholdLedger = ContactMessageLedger(thresholdRepository)
        assertEquals(null, thresholdLedger.followUpCheckpoint("threshold-contact"))
        assertEquals(ContactImageSendStatus.SENT_CONFIRMED, mediaRepository.loadAll().single().imageStatus)
        // This restored checkpoint has no active unfinished visit. This is not BACK evidence.
        assertFalse(restored.completeCurrentUnfinishedSession())

        val quota = AiReplyTaskSliceQuota()
        assertTrue(quota.record(confirmedReceipt, key(completed)))
        assertFalse(quota.record(confirmedReceipt, key(completed)))
        assertEquals(1, quota.completed)
        assertEquals("next", restored.evaluateListSnapshot(snapshot, false, 2).nextCandidate?.nameText)
    }

    private fun verifySharedHandoffDestinationEvidence(inbox: ChatPageSnapshot) {
        val confirmed = ObservationResult(ObservationStatus.CONFIRMED_PAGE, "test", inbox)
        val route = "private-inbox"
        fun matches(
            observation: ObservationResult = confirmed,
            page: ChatPageSnapshot = inbox,
            matchedRoute: String? = route
        ) = isConfirmedPrivateInboxRoute(
            observation, page, inbox.packageName, matchedRoute, route
        )

        assertTrue(matches())
        assertFalse(matches(observation = confirmed.copy(status = ObservationStatus.RAW_SNAPSHOT_AVAILABLE)))
        assertFalse(matches(observation = confirmed.copy(status = ObservationStatus.TEMPORARILY_UNAVAILABLE)))
        assertFalse(matches(observation = confirmed.copy(status = ObservationStatus.CONFIRMED_UNKNOWN)))
        assertFalse(matches(page = inbox.copy(packageName = "com.android.systemui")))
        assertFalse(matches(page = inbox.copy(pageKind = ChatPageKind.NON_CHAT)))
        assertFalse(matches(matchedRoute = null))
        assertFalse(matches(matchedRoute = "greetings"))
        // The same destination evidence cannot substitute for the two independent observations.
        val gate = PageRecoveryVerificationGate()
        assertFalse(gate.observe("normal-handoff", route))
        assertFalse(gate.observe("suspended-recovery", route))
        assertTrue(gate.observe("normal-handoff", route))
        assertEquals(1, gate.stableSamples("suspended-recovery"))
    }

    /** History changes eligibility, never the origin of an ordinary new run. */
    private fun verifyHistoricalMemoryCompensation() {
        val unread = candidate(0, "current unread", ChatUnreadStatus.UNREAD)
        val read = candidate(1, "read boundary", ChatUnreadStatus.READ)
        val below = candidate(2, "below boundary", ChatUnreadStatus.READ)
        val missing = candidate(3, "historical contact", ChatUnreadStatus.READ)
        val other = candidate(3, "last unrelated contact", ChatUnreadStatus.READ)
        val entry = UnfinishedPrivateSession(key(missing),
            ChatSessionManagementPolicy.stableSessionKeyForTitle(missing.nameText),
            ChatSessionManagementPolicy.stableSessionKeyForVerifiedContact("historical-contact-id"),
            "historical-conversation", 1L, replyRequestKey = "a".repeat(64))
        fun page(a: ChatListCandidateSnapshot, b: ChatListCandidateSnapshot,
                 first: Int, last: Int) = snapshot(a, b).copy(
            windowGeneration = 1L,
            chatListCollectionRowCount = 4,
            chatListVisibleCollectionRows = (first..last).toList(),
            chatListCanScrollBackward = first > 0,
            chatListCanScrollForward = last < 3
        )
        val top = page(unread, read, 0, 1)
        val boundary = page(read, below, 1, 2)
        val bottom = page(below, other, 2, 3)
        val target = page(below, missing, 2, 3)
        val saved = PrivateMessagesTraversalTaskExecutor().apply {
            phase = SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP
            atTop = true
            initialInboxPositionCheckCompleted = true
            initialUnreadGateSwipeCompleted = true
            lockedUnreadSetFinalized = true
            attemptedSessionKeys += key(unread)
            lockedUnreadSessionKeys += key(unread)
            prepareConfirmedSendReturnCheckpoint(runGeneration = checkpointRunGeneration, sendConfirmationId = "durable-receipt", observedVisit = true, currentSessionKey = null)
            recordVerifiedViewport(top)
        }.checkpoint().copy(unfinishedSessions = listOf(entry))

        fun ordinaryPass(withHistory: Boolean = true): PrivateMessagesTraversalTaskExecutor {
            val executor = PrivateMessagesTraversalTaskExecutor().apply {
                restoreForNewRun(if (withHistory) saved else saved.copy(unfinishedSessions = emptyList()))
            }
            assertEquals(SessionListTraversalPhase.POSITIONING_AT_BOTTOM, executor.phase)
            assertFalse(executor.lockedUnreadSetFinalized)
            assertFalse(executor.atTop)
            assertTrue(executor.attemptedSessionKeys.isEmpty())
            assertEquals("durable-receipt", executor.checkpointLastSuccessfulTaskId)
            assertEquals(if (withHistory) listOf(entry) else emptyList<UnfinishedPrivateSession>(),
                executor.checkpoint().unfinishedSessions)
            executor.initialInboxPositionCheckCompleted = true
            val first = executor.evaluateListSnapshot(top, false, 2)
            assertEquals(PrivateMessagesUnreadAdmissionDecision.CONTINUE_BOTTOM_POSITIONING, first.unreadAdmissionDecision)
            assertNull(first.nextCandidate)
            assertFalse(executor.canBeginIncompleteUnreadRelocation(top))
            assertEquals(PrivateMessagesUnreadAdmissionDecision.WAIT_FOR_UNREAD_BOUNDARY_CONFIRMATION,
                executor.evaluateListSnapshot(boundary, false, 2).unreadAdmissionDecision)
            assertEquals(PrivateMessagesUnreadAdmissionDecision.UNREAD_BOUNDARY_CONFIRMED,
                executor.evaluateListSnapshot(boundary, false, 2).unreadAdmissionDecision)
            // Ordinary bottom-to-top processing consumes the current unread row.
            executor.pendingScrollBaseline = executor.scrollPositionKeys(boundary)
            executor.pendingScrollToTop = true
            assertEquals(unread.nameText, executor.evaluateListSnapshot(top, false, 2).nextCandidate?.nameText)
            executor.attemptedSessionKeys += key(unread)
            executor.atTop = true
            executor.recordVerifiedViewport(top)
            return executor
        }

        val withoutMemory = ordinaryPass(false)
        assertFalse(withoutMemory.beginIncompleteUnreadRelocation(top))

        fun compensate(): PrivateMessagesTraversalTaskExecutor {
            val executor = ordinaryPass()
            assertTrue(executor.beginIncompleteUnreadRelocation(top))
            assertTrue(executor.historicalRelocationActive)
            executor.pendingScrollBaseline = executor.scrollPositionKeys(top)
            executor.pendingScrollToTop = false
            repeat(2) {
                assertEquals(PrivateMessagesUnreadAdmissionDecision.CONTINUE_BOTTOM_POSITIONING,
                    executor.evaluateListSnapshot(boundary, false, 2).unreadAdmissionDecision)
                assertTrue("Ordinary READ boundary must not terminate history compensation",
                    executor.historicalRelocationActive)
            }
            return executor
        }

        val found = compensate()
        found.pendingScrollBaseline = found.scrollPositionKeys(boundary)
        found.pendingScrollToTop = false
        assertEquals(missing.nameText, found.evaluateListSnapshot(target, false, 2).nextCandidate?.nameText)
        assertEquals(listOf(entry), found.checkpoint().unfinishedSessions)
        assertFalse(found.historicalRelocationActive)
        assertTrue(found.completeVerifiedReturn(entry) { persisted ->
            assertTrue(persisted.unfinishedSessions.isEmpty())
            assertEquals("durable-receipt", persisted.lastSuccessfulTaskId)
        })
        assertTrue(found.checkpoint().unfinishedSessions.isEmpty())

        val absent = compensate()
        absent.pendingScrollBaseline = absent.scrollPositionKeys(boundary)
        absent.pendingScrollToTop = false
        assertEquals(PrivateMessagesUnreadAdmissionDecision.CONTINUE_BOTTOM_POSITIONING,
            absent.evaluateListSnapshot(bottom, false, 2).unreadAdmissionDecision)
        repeat(2) {
            absent.pendingScrollBaseline = absent.scrollPositionKeys(bottom)
            absent.pendingScrollToTop = false
            val result = absent.evaluateListSnapshot(bottom, false, 2)
            if (it == 1) assertEquals(PrivateMessagesScrollObservationDecision.BOTTOM_BOUNDARY_CANDIDATE,
                result.scrollDecision)
        }
        assertTrue(runCatching {
            absent.retireMissingHistoricalSessionsAtConfirmedBottom(bottom) { error("checkpoint failure") }
        }.isFailure)
        assertEquals(listOf(entry), absent.checkpoint().unfinishedSessions)
        assertEquals(1, absent.retireMissingHistoricalSessionsAtConfirmedBottom(bottom) { persisted ->
            assertTrue(persisted.unfinishedSessions.isEmpty())
            assertEquals("durable-receipt", persisted.lastSuccessfulTaskId)
        })
        absent.confirmPhysicalEndForReturnTraversal()
        assertTrue(absent.pendingKnownUnreadKeys().isEmpty())
        assertFalse(absent.historicalRelocationActive)
        assertEquals(SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP, absent.phase)

        val interrupted = compensate()
        interrupted.clearRecoveryViewportEvidence()
        assertEquals(0, interrupted.retireMissingHistoricalSessionsAtConfirmedBottom(bottom) {
            error("An interrupted search cannot publish absence")
        })
        assertEquals(listOf(entry), interrupted.checkpoint().unfinishedSessions)
    }

    /** Old viewport debt has no new-run authority; named work still needs fresh proof. */
    private fun verifyNewRunAndLiveUnreadRecoveryIsolation() {
        val original = candidate(0, "old unknown row", ChatUnreadStatus.UNKNOWN)
        val originalKey = key(original)
        val independent = candidate(1, "independent read row", ChatUnreadStatus.READ)
        val oldViewport = snapshot(original).copy(windowGeneration = 1L)
        val freshViewport = snapshot(independent).copy(windowGeneration = 1L)
        val saved = PrivateMessagesTraversalTaskExecutor().apply {
            recordVerifiedViewport(oldViewport)
            normalInboxUnreadStateUnknown = true
        }.checkpoint()
        val executor = PrivateMessagesTraversalTaskExecutor()
        val normalized = executor.restoreForNewRun(saved)
        assertFalse(normalized.normalInboxUnreadStateUnknown)
        assertTrue(normalized.unknownUnreadViewportKeys.isEmpty())
        assertEquals(PrivateListRecoveryFaultEvidence.NOT_APPLICABLE,
            assessPrivateListRecoveryFault(normalized, "NEW_RUN_MEMORY_CHECKPOINT", freshViewport))
        assertEquals(PrivateListRecoveryFaultEvidence.ORIGINAL_UNKNOWN_STILL_BLOCKED,
            assessPrivateListRecoveryFault(saved, "SERVICE_RECONNECT_CHECKPOINT", freshViewport))
        assertEquals(PrivateMessagesUnreadAdmissionDecision.UNKNOWN_BLOCKED,
            executor.evaluateUnreadAdmission(oldViewport))

        val named = saved.copy(unresolvedUnknownUnreadKeys = setOf(originalKey),
            unresolvedIncompleteUnreadKeys = setOf("unnamed:old-geometry"))
        val freshMemory = executor.restoreForNewRun(named)
        assertEquals(setOf("identity:$originalKey"), freshMemory.unresolvedIncompleteUnreadKeys)
        assertTrue(freshMemory.unresolvedUnknownUnreadKeys.isEmpty())
        assertFalse(freshMemory.lockedUnreadSetFinalized)
        assertEquals(PrivateListRecoveryFaultEvidence.LOCAL_REMEDIATION,
            assessPrivateListRecoveryFault(freshMemory, "NEW_RUN_MEMORY_CHECKPOINT", freshViewport))
        assertTrue(executor.observeIncompleteUnreadEvidence(freshViewport))
        // No selection or false READ while the named anomaly remains unresolved.
        assertNull(executor.evaluateListSnapshot(oldViewport, false, 2).nextCandidate)
        val repairedRow = candidate(0, "old unknown row", ChatUnreadStatus.READ)
        assertEquals(originalKey, key(repairedRow))
        val repaired = snapshot(repairedRow).copy(windowGeneration = 1L)
        assertFalse(executor.observeIncompleteUnreadEvidence(repaired))

        val live = PrivateMessagesTraversalTaskExecutor().apply { restore(named.copy(unresolvedIncompleteUnreadKeys = emptySet())) }
        assertTrue(live.normalInboxUnreadStateUnknown)
        assertEquals(setOf(originalKey), live.unresolvedUnknownUnreadKeys)
        assertEquals(PrivateListRecoveryFaultEvidence.LOCAL_REMEDIATION,
            assessPrivateListRecoveryFault(live.checkpoint(), "INITIAL_UNREAD_STATE_UNKNOWN", freshViewport))
        assertEquals(PrivateListRecoveryFaultEvidence.ORIGINAL_UNKNOWN_STILL_BLOCKED,
            assessPrivateListRecoveryFault(live.checkpoint(), "INITIAL_UNREAD_STATE_UNKNOWN", oldViewport))
        assertNull(live.evaluateListSnapshot(oldViewport, false, 2).nextCandidate)
    }

    /** Cold restore between platform click and detail verification uses the same
     * unfinished ledger, not a guessed successful navigation or a saved locator. */
    private fun verifyInterruptedTapAndTerminalReturnMemory() {
        val unread = candidate(0, "interrupted contact", ChatUnreadStatus.UNREAD)
        val read = candidate(0, "interrupted contact", ChatUnreadStatus.READ)
        assertEquals(key(unread), key(read))
        val inbox = snapshot(read).copy(windowGeneration = 1L)
        val detail = inbox.copy(pageKind = ChatPageKind.CHAT_DETAIL_CANDIDATE,
            chatTitleText = "与${unread.nameText}对话", messageListTarget = unread.rowTarget)
        val executor = PrivateMessagesTraversalTaskExecutor()
        assertTrue(runCatching {
            executor.prepareSessionTapMemory(unread, 1L) { error("disk unavailable") }
        }.isFailure)
        assertTrue(executor.checkpoint().unfinishedSessions.isEmpty())
        var durable = executor.checkpoint()
        val (pending, created) = requireNotNull(executor.prepareSessionTapMemory(unread, 1L) { durable = it })
        assertTrue(created)
        assertTrue(pending.awaitingDetailVerification)
        assertNull(pending.replyRequestKey)
        assertEquals(listOf(pending), durable.unfinishedSessions)
        assertTrue(durable.attemptedSessionKeys.isEmpty())
        // The click changed the platform badge to READ before the process died.
        val cold = PrivateMessagesTraversalTaskExecutor().apply { restoreForNewRun(durable) }
        assertFalse(cold.lockedUnreadSetFinalized)
        assertNull(cold.evaluateListSnapshot(inbox, false, 2).nextCandidate)
        assertTrue(cold.canRecoverInterruptedRow(inbox, read))
        val (same, isNew) = requireNotNull(cold.prepareSessionTapMemory(read, 2L) { durable = it })
        assertFalse(isNew)
        assertEquals(pending, same)
        cold.beginSession(read, key(read), null)
        assertTrue(cold.recoveringUnfinishedSession)
        assertFalse(cold.recordVerifiedVisitReplyRequestKey("a".repeat(64)))
        assertFalse(cold.recordVerifiedDetailEntry(detail.copy(chatTitleText = "与wrong contact对话"), 2L))
        assertTrue(cold.recordVerifiedDetailEntry(detail, 2L))
        val verified = requireNotNull(cold.currentUnfinishedSession())
        assertFalse(verified.awaitingDetailVerification)
        assertEquals(pending.openedAtMillis, verified.openedAtMillis)
        assertEquals(detail.conversationIdentityKey(), verified.conversationKey)
        assertFalse(cold.discardUnsubmittedTapMemory(pending) { error("old intent must not retire the upgraded visit") })
        // A terminal outcome does not discharge the navigation debt until fresh inbox proof.
        assertTrue(runCatching {
            cold.markCurrentUnfinishedReturnPending { error("disk unavailable") }
        }.isFailure)
        assertEquals(verified, cold.currentUnfinishedSession())
        assertTrue(cold.markCurrentUnfinishedReturnPending { durable = it })
        val returning = PrivateMessagesTraversalTaskExecutor().apply { restoreForNewRun(durable) }
        assertFalse(returning.canRecoverInterruptedRow(inbox, read))
        assertFalse(returning.hasHistoricalRelocationDebt())
        assertTrue(runCatching {
            returning.retireTerminalReturns { error("disk unavailable") }
        }.isFailure)
        assertEquals(1, returning.checkpoint().unfinishedSessions.size)
        assertEquals(1, returning.retireTerminalReturns { durable = it })
        assertTrue(durable.unfinishedSessions.isEmpty())
        assertEquals(0, returning.retireTerminalReturns { error("no double retirement") })
        // Explicit non-dispatch is the only pre-navigation cleanup; an existing visit
        // is never deleted merely because a new retry was deferred.
        val notDispatched = PrivateMessagesTraversalTaskExecutor()
        val (intent, _) = requireNotNull(notDispatched.prepareSessionTapMemory(unread, 3L) { durable = it })
        assertTrue(notDispatched.discardUnsubmittedTapMemory(intent) { durable = it })
        assertTrue(durable.unfinishedSessions.isEmpty())
    }

    private fun key(candidate: ChatListCandidateSnapshot): String =
        ChatSessionManagementPolicy.stableSessionKey(candidate)

    private fun snapshot(vararg candidates: ChatListCandidateSnapshot) = ChatPageSnapshot(
        packageName = "com.immomo.momo",
        activityClass = "MaintabActivity",
        pageKind = ChatPageKind.CHAT_LIST,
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

    private fun candidate(rowIndex: Int, name: String, unread: ChatUnreadStatus) =
        ChatListCandidateSnapshot(
            rowIndex = rowIndex,
            rowTarget = NodeTarget(
                WindowRef("com.immomo.momo", "MaintabActivity", 1, 1),
                NodePath(listOf(0, rowIndex)),
                expectedClassName = "android.widget.RelativeLayout"
            ),
            rowBounds = ScreenRect(0, 100 + rowIndex * 150, 720, 240 + rowIndex * 150),
            rowVisibleToUser = true,
            intersectsViewport = true,
            fullyInsideViewport = true,
            rowBoundsValid = true,
            avatarBounds = ScreenRect(20, 110 + rowIndex * 150, 110, 200 + rowIndex * 150),
            avatarPath = NodePath(listOf(0, rowIndex, 0)),
            nameText = name,
            nameSource = ChatNodeTextSource.NODE_TEXT,
            nameNodePath = NodePath(listOf(0, rowIndex, 1)),
            nameBounds = ScreenRect(150, 110 + rowIndex * 150, 380, 140 + rowIndex * 150),
            nameNodeVisibleToUser = true,
            nameBoundsIntersectViewport = true,
            nameBoundsFullyInsideViewport = true,
            nameBoundsValid = true,
            previewText = "preview-$rowIndex",
            previewSource = ChatNodeTextSource.NODE_TEXT,
            previewNodePath = NodePath(listOf(0, rowIndex, 2)),
            previewBounds = ScreenRect(150, 150 + rowIndex * 150, 620, 190 + rowIndex * 150),
            previewNodeVisibleToUser = true,
            previewBoundsIntersectViewport = true,
            previewBoundsFullyInsideViewport = true,
            previewBoundsValid = true,
            timestampText = "10:20",
            timestampSource = ChatNodeTextSource.NODE_TEXT,
            timestampNodePath = null,
            timestampBounds = null,
            timestampNodeVisibleToUser = false,
            statusNewNodePresent = false,
            unreadStatus = unread,
            selectionClass = "PRIVATE_CHAT",
            rowClippedAtViewportEdge = false
        )

    // Focused component protection; the existing golden closure and its assertions remain intact.
    @Test
    fun partialReadTopCannotCloseAdmissionAndReadMiddleDoesNotHideLowerUnread() = UnreadBoundaryFixture().partialReadTopCannotCloseAdmissionAndReadMiddleDoesNotHideLowerUnread()

    @Test
    fun unknownAdmissionCannotClearOnDifferentViewportOrTruncatedOrStillUnknown() = UnreadBoundaryFixture().unknownAdmissionCannotClearOnDifferentViewportOrTruncatedOrStillUnknown()

    @Test
    fun p5UnknownEvidenceResolvesIndividuallyAndNeverByMissingOrTruncatedRows() = UnreadBoundaryFixture().p5UnknownEvidenceResolvesIndividuallyAndNeverByMissingOrTruncatedRows()

    @Test
    fun f02InvisibleChildEvidenceIsTrackedUntilOriginalRowHasCompleteFreshProof() = UnreadBoundaryFixture().f02InvisibleChildEvidenceIsTrackedUntilOriginalRowHasCompleteFreshProof()

    private class UnreadBoundaryFixture {
        private fun key(row: ChatListCandidateSnapshot) = ChatSessionManagementPolicy.stableSessionKey(row)

        fun unknownAdmissionCannotClearOnDifferentViewportOrTruncatedOrStillUnknown() {
            val executor = PrivateMessagesTraversalTaskExecutor().apply {
                initialUnreadGateSwipeCompleted = true
            }
            val known = candidate(0, "Known", ChatUnreadStatus.UNREAD)
            val unknown = candidate(1, "Unknown", ChatUnreadStatus.UNKNOWN)
            assertEquals(PrivateMessagesUnreadAdmissionDecision.CONTINUE_BOTTOM_POSITIONING,
                executor.evaluateListSnapshot(snapshot(known, unknown), false, 2).unreadAdmissionDecision)

            val different = snapshot(candidate(0, "Other", ChatUnreadStatus.UNREAD))
            assertEquals(PrivateMessagesUnreadAdmissionDecision.CONTINUE_BOTTOM_POSITIONING,
                executor.evaluateListSnapshot(different, false, 2).unreadAdmissionDecision)
            assertTrue(executor.normalInboxUnreadStateUnknown)

            val stillUnknown = snapshot(known, unknown)
            assertEquals(PrivateMessagesUnreadAdmissionDecision.CONTINUE_BOTTOM_POSITIONING,
                executor.evaluateListSnapshot(stillUnknown, false, 2).unreadAdmissionDecision)
            val resolvedButIncomplete = snapshot(known, candidate(1, "Unknown", ChatUnreadStatus.READ))
                .copy(chatListExtractionTruncated = true)
            assertEquals(PrivateMessagesUnreadAdmissionDecision.UNKNOWN_BLOCKED,
                executor.evaluateListSnapshot(resolvedButIncomplete, false, 2).unreadAdmissionDecision)
            assertTrue(executor.normalInboxUnreadStateUnknown)
        }

        fun p5UnknownEvidenceResolvesIndividuallyAndNeverByMissingOrTruncatedRows() {
            val executor = PrivateMessagesTraversalTaskExecutor()
            val a = candidate(0, "Unknown A", ChatUnreadStatus.UNKNOWN)
            val b = candidate(1, "Unknown B", ChatUnreadStatus.UNKNOWN)
            assertTrue(executor.observeUnreadBlockers(snapshot(a, b)))
            val movedA = candidate(3, "Unknown A", ChatUnreadStatus.READ, top = 700)
            assertTrue(executor.observeUnreadBlockers(snapshot(movedA).copy(chatListExtractionTruncated = true)))
            assertEquals(setOf(key(a), key(b)), executor.unresolvedUnknownUnreadKeys)
            assertTrue(executor.observeUnreadBlockers(snapshot(movedA)))
            assertEquals(setOf(key(b)), executor.unresolvedUnknownUnreadKeys)
            val movedB = candidate(4, "Unknown B", ChatUnreadStatus.UNREAD, top = 850)
            assertFalse(executor.observeUnreadBlockers(snapshot(movedB)))
            assertTrue(executor.unresolvedUnknownUnreadKeys.isEmpty())
        }

        fun f02InvisibleChildEvidenceIsTrackedUntilOriginalRowHasCompleteFreshProof() {
            val executor = PrivateMessagesTraversalTaskExecutor().apply {
                initialUnreadGateSwipeCompleted = true
                phase = SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP
                lockedUnreadSetFinalized = true
            }
            val healthy = candidate(0, "Independent", ChatUnreadStatus.UNREAD)
            val damagedName = candidate(1, "Pending name", ChatUnreadStatus.UNREAD, nameNodeVisible = false)
            val damagedPreview = candidate(2, "Pending preview", ChatUnreadStatus.UNREAD, previewNodeVisible = false)
            val first = executor.evaluateListSnapshot(snapshot(healthy, damagedName, damagedPreview), false, 2)
            assertTrue(first.incompleteUnreadEvidenceBlocked)
            assertTrue(first.incompleteUnreadAllowsIndependentTraversal)
            assertEquals(healthy, first.nextCandidate)
            assertEquals(2, executor.unresolvedIncompleteUnreadKeys.size)
            assertTrue(executor.attemptedSessionKeys.isEmpty())
            val restored = PrivateMessagesTraversalTaskExecutor().apply { restore(executor.checkpoint()) }
            assertTrue(restored.observeIncompleteUnreadEvidence(snapshot(healthy)))
            val repairedName = candidate(1, "Pending name", ChatUnreadStatus.UNREAD)
            val repairedPreview = candidate(2, "Pending preview", ChatUnreadStatus.READ)
            assertFalse(restored.observeIncompleteUnreadEvidence(snapshot(healthy, repairedName, repairedPreview)))
            assertTrue(key(repairedName) in restored.pendingKnownUnreadKeys())
            assertFalse(key(repairedPreview) in restored.attemptedSessionKeys)
            assertTrue(restored.unresolvedIncompleteUnreadKeys.isEmpty())
        }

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

        fun partialReadTopCannotCloseAdmissionAndReadMiddleDoesNotHideLowerUnread() {
            val executor = PrivateMessagesTraversalTaskExecutor()
            val top = viewport(0, 2, 8)
            val middle = viewport(2, 2, 8)
            val hiddenUnread = viewport(4, 2, 8, setOf(5))
            val suffix = viewport(6, 2, 8)
            assertEquals(true, executor.collectionBoundaryEvidence(top, toTop = true))
            assertEquals(false, executor.collectionBoundaryEvidence(top, toTop = false))
            repeat(2) {
                val result = executor.evaluateListSnapshot(top, false, 2)
                assertEquals(PrivateMessagesUnreadAdmissionDecision.CONTINUE_BOTTOM_POSITIONING, result.unreadAdmissionDecision)
                assertFalse(executor.lockedUnreadSetFinalized)
                assertEquals(null, result.nextCandidate)
            }
            repeat(2) {
                assertEquals(PrivateMessagesUnreadAdmissionDecision.CONTINUE_BOTTOM_POSITIONING,
                    executor.evaluateListSnapshot(middle, false, 2).unreadAdmissionDecision)
                assertFalse(executor.lockedUnreadSetFinalized)
            }
            assertEquals(PrivateMessagesUnreadAdmissionDecision.CONTINUE_BOTTOM_POSITIONING,
                executor.evaluateListSnapshot(hiddenUnread, false, 2).unreadAdmissionDecision)
            assertTrue(executor.normalInboxHadUnread)
            assertEquals(PrivateMessagesUnreadAdmissionDecision.WAIT_FOR_UNREAD_BOUNDARY_CONFIRMATION,
                executor.evaluateListSnapshot(suffix, false, 2).unreadAdmissionDecision)
            assertEquals(PrivateMessagesUnreadAdmissionDecision.UNREAD_BOUNDARY_CONFIRMED,
                executor.evaluateListSnapshot(suffix, false, 2).unreadAdmissionDecision)
            executor.pendingScrollBaseline = executor.scrollPositionKeys(suffix)
            executor.pendingScrollToTop = true
            assertEquals("Contact 5", executor.evaluateListSnapshot(hiddenUnread, false, 2).nextCandidate?.nameText)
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

    @Test
    fun refusesWhenFreshCandidateIsNoLongerExplicitlyUnread() = FreshSessionFixture().refusesWhenFreshCandidateIsNoLongerExplicitlyUnread()

    @Test
    fun reacquiresUniqueIdentityAfterChildIndexAndCoordinatesChange() = FreshSessionFixture().reacquiresUniqueIdentityAfterChildIndexAndCoordinatesChange()

    @Test
    fun delayedDispatchRejectsMovedReadDuplicateOrMissingTargetAndAcceptsUnchangedRow() = FreshSessionFixture().delayedDispatchRejectsMovedReadDuplicateOrMissingTargetAndAcceptsUnchangedRow()

    private class FreshSessionFixture {
        fun refusesWhenFreshCandidateIsNoLongerExplicitlyUnread() {
            var dispatches = 0
            val changedCandidate = candidate(unreadStatus = ChatUnreadStatus.UNKNOWN)
            val executor = executor(
                snapshotProvider = { validSnapshot(changedCandidate) },
                onDispatch = { dispatches++ }
            )

            val result = executor.openSession(key(candidate()), candidate().rowTarget.window, emptySet()) { _, _, _, _ -> }

            assertTrue(result is PrivateMessagesTaskExecutor.Attempt.Rejected)
            assertEquals(
                PrivateMessagesTaskExecutor.RejectionReason.UNREAD_ADMISSION_CHANGED,
                (result as PrivateMessagesTaskExecutor.Attempt.Rejected).reason
            )
            assertEquals(ChatUnreadStatus.UNKNOWN, result.unreadStatus)
            assertEquals(0, dispatches)
        }

        fun reacquiresUniqueIdentityAfterChildIndexAndCoordinatesChange() {
            val selected = candidate()
            val moved = candidate(rowIndex = 3, top = 650)
            val other = candidate(rowIndex = 0, top = 200, name = "Other")
            var dispatched: GestureIntentRequest? = null
            val executor = executor(
                snapshotProvider = { validSnapshot().copy(chatListCandidates = listOf(other, moved)) },
                onDispatch = { dispatched = it }
            )
            val result = executor.openSession(key(selected), selected.rowTarget.window, emptySet()) { _, _, _, _ -> }
            assertTrue(result is PrivateMessagesTaskExecutor.Attempt.Submitted)
            assertEquals(moved, (result as PrivateMessagesTaskExecutor.Attempt.Submitted).candidate)
            val tap = requireNotNull(dispatched).intent as GestureIntent.Tap
            assertEquals(moved.rowBounds, tap.targetBounds)
            assertEquals(ScreenRect(100, 670, 300, 750), tap.preferredBounds)
            assertTrue(requireNotNull(dispatched).description.contains("会话行 4"))
        }

        fun delayedDispatchRejectsMovedReadDuplicateOrMissingTargetAndAcceptsUnchangedRow() {
            val selected = candidate()
            var current = validSnapshot(selected)
            var listener: GestureExecutionListener? = null
            val executor = executor(snapshotProvider = { current },
                onListener = { listener = it }, onDispatch = {})
            val attempt = executor.openSession(key(selected), selected.rowTarget.window, emptySet()) { _, _, _, _ -> }
            val result = attempt as PrivateMessagesTaskExecutor.Attempt.Submitted
            val guard = requireNotNull(listener)
            assertTrue(guard.isDispatchTargetCurrent(result.requestId))
            current = validSnapshot(candidate(rowIndex = 3, top = 650))
            assertFalse(guard.isDispatchTargetCurrent(result.requestId))
            current = validSnapshot(candidate(unreadStatus = ChatUnreadStatus.READ))
            assertFalse(guard.isDispatchTargetCurrent(result.requestId))
            current = validSnapshot().copy(chatListCandidates = listOf(selected, candidate(rowIndex = 1, top = 500)))
            assertFalse(guard.isDispatchTargetCurrent(result.requestId))
            current = validSnapshot().copy(chatListCandidates = listOf(candidate(name = "Other")))
            assertFalse(guard.isDispatchTargetCurrent(result.requestId))
            current = validSnapshot(selected)
            assertTrue(guard.isDispatchTargetCurrent(result.requestId))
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

    @Test
    fun explicitUnknownDirectionBlocksGeometricGuessing() = MessageIdentityFixture().explicitUnknownDirectionBlocksGeometricGuessing()

    @Test
    fun identicalVisibleMessagesReceiveDistinctStableOccurrenceIds() = MessageIdentityFixture().identicalVisibleMessagesReceiveDistinctStableOccurrenceIds()

    @Test
    fun appendingReplyPreservesAllExistingLogicalIdsAndObservationCounts() = MessageIdentityFixture().appendingReplyPreservesAllExistingLogicalIdsAndObservationCounts()

    private class MessageIdentityFixture {
        private val parser = ChatMessageParser()

        private val listBounds = ScreenRect(0, 100, 1_000, 1_800)

        fun explicitUnknownDirectionBlocksGeometricGuessing() {
            val result = parser.parse(
                listOf(
                    candidate(
                        rowIndex = 0,
                        bubble = ScreenRect(40, 200, 340, 280),
                        text = "结构线索冲突",
                        explicit = ChatMessageDirection.UNKNOWN
                    )
                )
            ).single()

            assertEquals(ChatMessageDirection.UNKNOWN, result.direction)
            assertEquals(DirectionEvidence.AMBIGUOUS, result.directionEvidence)
        }

        fun identicalVisibleMessagesReceiveDistinctStableOccurrenceIds() {
            val rows = listOf(
                candidate(0, ScreenRect(40, 200, 340, 270), "重复内容", time = "10:20"),
                candidate(1, ScreenRect(40, 300, 340, 370), "重复内容", time = "10:20")
            )

            val first = parser.parse(rows)
            val second = parser.parse(rows)

            assertEquals(first.map { it.id }, second.map { it.id })
            assertNotEquals(first[0].id, first[1].id)
        }

        fun appendingReplyPreservesAllExistingLogicalIdsAndObservationCounts() {
            val incoming = listOf(
                candidate(0, ScreenRect(40, 200, 340, 270), "你好"),
                candidate(1, ScreenRect(40, 300, 340, 370), "你好")
            )
            val reply = candidate(2, ScreenRect(660, 400, 960, 470), "你好")
            // Exercise both the parser fallback and the adapter-supplied complete-row signature.
            for (adapterSupplied in listOf(false, true)) {
                fun parse(rows: List<ChatMessageCandidate>) = parser.parse(
                    if (adapterSupplied) {
                        val bounds = rows.map { it.rowBounds }
                        rows.mapIndexed { index, row ->
                            row.copy(neighborSignature = ChatMessageIdentity.neighborSignature(bounds, index))
                        }
                    } else rows
                )
                val before = parse(incoming)
                val after = parse(incoming + reply)
                assertEquals(before.map { it.stableLogicalMessageId },
                    after.take(2).map { it.stableLogicalMessageId })
                assertEquals(3, after.map { it.stableLogicalMessageId }.distinct().size)
                val batch = ChatMessageBatch(
                    status = MessageReadStatus.SUCCESS,
                    windowSessionKey = "verified-chat-window",
                    messages = before,
                    scannedRowCount = before.size,
                    candidateRowCount = before.size,
                    truncated = false,
                    capturedAtMillis = 100L
                )
                val index = ChatMessageObservationIndex()
                index.observe("contact-a", batch)
                val result = index.observe("contact-a", batch.copy(
                    messages = after, scannedRowCount = after.size,
                    candidateRowCount = after.size, capturedAtMillis = 200L
                ))
                assertEquals(3, result?.uniqueMessageFingerprintCount)
                assertEquals(2, result?.repeatedObservationCount)
                assertEquals(listOf(2, 2, 1), index.snapshot().map { it.observationCount })
            }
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

    @Test
    fun ordinaryReadRetryCleanupDoesNotErasePendingSendProofBackoff() = ReadArbitrationFixture().ordinaryReadRetryCleanupDoesNotErasePendingSendProofBackoff()

    @Test
    fun duplicateAdapterCallbacksDeliverOnlyTheFirstBatch() = ReadArbitrationFixture().duplicateAdapterCallbacksDeliverOnlyTheFirstBatch()

    @Test
    fun onlyNewestPendingSnapshotIsReadAfterCurrentRequestCompletes() = ReadArbitrationFixture().onlyNewestPendingSnapshotIsReadAfterCurrentRequestCompletes()

    private class ReadArbitrationFixture {
        fun ordinaryReadRetryCleanupDoesNotErasePendingSendProofBackoff() {
            val scheduler = SharedMessageReadScheduler()
            val coordinator = coordinator(scheduler, SharedTestMessagePort(), inspect = { snapshot("chat") })
            val pageOwner = MomoPageObservationCoordinator(
                sharedCoordinator = PageObservationCoordinator(scheduler), fullInspectionDebounceMs = 250L,
                regionRefreshDebounceMs = 450L, maxEventBurstInspectionWaitMs = 1_200L,
                runFullInspection = {}, runRegionRefresh = {}
            )
            pageOwner.deferredSendProofRetryAttempt = 3
            coordinator.renewVisit()
            coordinator.invalidateMessageReadTransaction()
            coordinator.cancelMessageReadRetry()
            assertEquals(3, pageOwner.deferredSendProofRetryAttempt)
        }

        fun duplicateAdapterCallbacksDeliverOnlyTheFirstBatch() {
            val snapshot = snapshot("duplicate")
            val scheduler = SharedMessageReadScheduler()
            val port = SharedTestMessagePort()
            var deliveredIds = mutableListOf<Long>()
            val coordinator = coordinator(
                scheduler = scheduler,
                port = port,
                inspect = { snapshot },
                onResult = { _, result, _ -> deliveredIds += result.capturedAtMillis }
            )

            coordinator.request(snapshot)
            val callback = requireNotNull(port.pendingCallback)
            callback(batch(capturedAt = 1L))
            callback(batch(capturedAt = 2L))
            scheduler.runNext(0L)

            assertEquals(listOf(1L), deliveredIds)
        }

        fun onlyNewestPendingSnapshotIsReadAfterCurrentRequestCompletes() {
            val first = snapshot("first")
            val stalePending = snapshot("stale-pending")
            val newestPending = snapshot("newest-pending")
            val scheduler = SharedMessageReadScheduler()
            val port = SharedTestMessagePort()
            val coordinator = coordinator(
                scheduler = scheduler,
                port = port,
                inspect = { null },
                current = { _, _, _ -> true }
            )

            coordinator.request(first)
            coordinator.request(stalePending)
            coordinator.request(newestPending)
            requireNotNull(port.pendingCallback)(batch())
            scheduler.runNext(0L)

            assertEquals(2, port.requestedSnapshots.size)
            assertEquals(first, port.requestedSnapshots[0])
            assertEquals(newestPending, port.requestedSnapshots[1])
            assertTrue(coordinator.isInFlight)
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

    @Test
    fun abandonedPreloadCannotBeConsumedByDifferentContactEvenWithSameTitle() = HistoryIsolationFixture().abandonedPreloadCannotBeConsumedByDifferentContactEvenWithSameTitle()

    @Test
    fun mismatchedPreloadIsClearedEvenWhenFreshHistoryReadFails() = HistoryIsolationFixture().mismatchedPreloadIsClearedEvenWhenFreshHistoryReadFails()

    private class HistoryIsolationFixture {
        private fun identity(id: String) =
            ContactRowIdentity("snapshot", "temporary", id, ContactIdentityConfidence.PLATFORM_ID_VERIFIED)

        private fun history(id: String) =
            VerifiedDraftHistory("", id, "momo-direct-$id", emptyList(), "LOCAL_PLATFORM_CONTACT")
        private val context = ContactHistoryResolver.DraftHistoryPreload.Context(
            "visit-1", 7L, "AI_REPLY_PRIVATE_MESSAGES",
            "com.immomo.momo|windowId=11|generation=2|conversation=same-title"
        )

        fun abandonedPreloadCannotBeConsumedByDifferentContactEvenWithSameTitle() {
            val a = identity("contact-a")
            val b = identity("contact-b")
            val historyA = history("contact-a")
            val historyB = history("contact-b")
            val reads = mutableListOf<String?>()
            val logs = mutableListOf<String>()
            val preload = ContactHistoryResolver.DraftHistoryPreload(
                { id, _ -> reads.add(id.contactId); if (id.contactId == a.contactId) historyA else historyB },
                { logs.add(it) }
            )
            preload.prepare(a, "same-title", context)
            assertSame(historyB, preload.consume(b, "same-title", context))
            assertEquals(listOf(a.contactId, b.contactId), reads)
            assertSame(historyA, preload.consume(a, "same-title", context))
            assertEquals(listOf(a.contactId, b.contactId, a.contactId), reads)
            assertTrue(logs.any { it.contains("预加载联系人或 visit/run/task/window 已变化") })
            assertTrue(logs.none { it.contains("contact-a") || it.contains("contact-b") })
        }

        fun mismatchedPreloadIsClearedEvenWhenFreshHistoryReadFails() {
            val a = identity("contact-a")
            val b = identity("contact-b")
            val historyA = history("contact-a")
            var reads = 0
            val preload = ContactHistoryResolver.DraftHistoryPreload(
                { id, _ ->
                    reads++
                    if (id.contactId == b.contactId) throw IllegalStateException("repository unavailable")
                    historyA
                }, {}
            )
            preload.prepare(a, null, context)
            assertNull(preload.consume(b, null, context))
            assertEquals(2, reads)
            assertSame(historyA, preload.consume(a, null, context))
            assertEquals(3, reads)
        }
    }

    @Test
    fun unverifiedIdentityCannotRequestModel() = ModelAdmissionFixture().unverifiedIdentityRequiresHumanReview()

    @Test
    fun cloudProcessingIsDeniedUntilUserConsentIsGranted() = ModelAdmissionFixture().cloudProcessingIsDeniedUntilUserConsentIsGranted()

    @Test
    fun unknownOrDuplicateJsonPropertiesAreRejected() = ModelAdmissionFixture().unknownOrDuplicateJsonPropertiesAreRejected()

    @Test
    fun finalOutboundGateRefusesContextWithOnlyVisualPlaceholders() = ModelAdmissionFixture().finalOutboundGateRefusesContextWithOnlyVisualPlaceholders()

    private class ModelAdmissionFixture {

        private val grantedConsent = AiModelCloudConsent { true }

        private fun context(content: String = "你好") = ConversationContext(
            contactId = "c1", conversationId = "v1",
            messages = listOf(AiModelMessage(AiModelMessage.Role.USER, content)),
            insertedCount = 1, duplicateCount = 0, rejectedCount = 0, hasVerifiedIncoming = true
        )

        fun unverifiedIdentityRequiresHumanReview() {
            val provider = SharedDecisionTestProvider(replyJson("你好"))
            val engine = AiReplyDecisionEngine(provider, grantedConsent)
            val result = engine.decide(AiReplyDecisionInput(context(), contactIdentityVerified = false, requestId = "r1"))
            assertEquals(AiReplyExecutionStatus.IDENTITY_RETRYABLE, execution(result).status)
            assertEquals(0, provider.callCount)
        }

        fun cloudProcessingIsDeniedUntilUserConsentIsGranted() {
            val provider = SharedDecisionTestProvider(replyJson("你好"))
            val engine = AiReplyDecisionEngine(provider)
            val result = engine.decide(AiReplyDecisionInput(context(), contactIdentityVerified = true, requestId = "r2"))
            assertEquals(AiReplyExecutionStatus.CLOUD_CONSENT_REQUIRED, execution(result).status)
            assertEquals("CLOUD_PROCESSING_CONSENT_REQUIRED", execution(result).status.reasonCode)
            assertEquals(0, provider.callCount)
        }

        fun unknownOrDuplicateJsonPropertiesAreRejected() {
            val unknown = """{"action":"REPLY","reason":"OK","draft":"hi","extra":true}"""
            val duplicate = """{"action":"REPLY","action":"WAIT","reason":"OK","draft":null}"""
            listOf(unknown, duplicate).forEachIndexed { index, output ->
                val result = AiReplyDecisionEngine(SharedDecisionTestProvider(output), grantedConsent).decide(
                    AiReplyDecisionInput(context(), contactIdentityVerified = true, requestId = "r6-$index")
                )
                assertEquals(AiReplyExecutionStatus.MODEL_OUTPUT_INVALID, execution(result).status)
                assertEquals("MODEL_OUTPUT_SCHEMA_INVALID", execution(result).status.reasonCode)
            }
        }

        private fun execution(result: AiReplyEvaluation): AiReplyEvaluation.Execution =
            result as AiReplyEvaluation.Execution

        private fun replyJson(draft: String) =
            """{"action":"REPLY","reason":"GREETING","draft":"${draft.replace("\\", "\\\\").replace("\"", "\\\"")}"}"""

        fun finalOutboundGateRefusesContextWithOnlyVisualPlaceholders() {
            val provider = SharedDecisionTestProvider(replyJson("你好"))
            val result = AiReplyDecisionEngine(provider, grantedConsent).decide(
                AiReplyDecisionInput(context("[图形/符号内容待确认] 在吗a"),
                    true, requestId = "p3-no-unverified")
            )
            assertEquals(AiReplyExecutionStatus.EMPTY_CONTEXT, execution(result).status)
            assertEquals(0, provider.callCount)
        }
    }

    @Test
    fun multiMessageTraceCompletesOnlyAfterBothSegmentsAreConfirmed() = SegmentConfirmationFixture().multiMessageTraceCompletesOnlyAfterBothSegmentsAreConfirmed()

    @Test
    fun unknownSendTraceNeverReportsOverallCompletionOrStartsNextSegment() = SegmentConfirmationFixture().unknownSendTraceNeverReportsOverallCompletionOrStartsNextSegment()

    @Test
    fun emptyModelOutputRetriesExactlyOnceAfterValidatedDelayAndThenWritesDraft() = SegmentConfirmationFixture().emptyModelOutputRetriesExactlyOnceAfterValidatedDelayAndThenWritesDraft()

    @Test
    fun emptyOutputRetryDoesNotCallModelAfterComposerChangedOrReset() = SegmentConfirmationFixture().emptyOutputRetryDoesNotCallModelAfterComposerChangedOrReset()

    @Test
    fun modelTransportFailureClosesLedgerAsRetryableAndAllowsFreshClaim() = SegmentConfirmationFixture().modelTransportFailureClosesLedgerAsRetryableAndAllowsFreshClaim()

    @Test
    fun staleModelCallbackAfterRunResetNeverWritesOrCreatesRetryProof() = SegmentConfirmationFixture().staleModelCallbackAfterRunResetNeverWritesOrCreatesRetryProof()

    @Test
    fun exhaustedModelRetryCannotConfirmBeforeFreshOutgoingEvidence() = SegmentConfirmationFixture().exhaustedModelRetryCannotConfirmBeforeFreshOutgoingEvidence()

    @Test
    fun malformedFinalReceiptGroupCannotCompleteAndFreshReadbackResumesWithoutResend() =
        SegmentConfirmationFixture().malformedFinalReceiptGroupCannotCompleteAndFreshReadbackResumesWithoutResend()

    @Test
    fun recoveredDuplicateReceiptGroupCannotConfirmOriginalVisit() =
        SegmentConfirmationFixture().recoveredDuplicateReceiptGroupCannotConfirmOriginalVisit()

    private class SegmentConfirmationFixture {
        fun malformedFinalReceiptGroupCannotCompleteAndFreshReadbackResumesWithoutResend() {
            val corruptions = listOf<(List<ReplySegmentTaskRecord>) -> List<ReplySegmentTaskRecord>>(
                { rows -> listOf(rows.last(), rows.last()) },
                { rows -> listOf(rows.first().copy(conversationKey = "other-chat"), rows.last()) },
                { rows -> listOf(rows.first().copy(requestId = "other-request"), rows.last()) },
                { rows -> listOf(rows.first(), rows.last().copy(segmentCount = 3)) },
                { rows -> listOf(rows.first().copy(confirmationId = rows.last().confirmationId), rows.last()) },
                { rows -> listOf(rows.first(), rows.last().copy(confirmationId = "different-final-receipt")) }
            )
            for (corrupt in corruptions) {
                val segments = SegmentLedger()
                val ledger = TaskLedger()
                val submissions = mutableListOf<String>()
                lateinit var f: Fixture
                f = Fixture(object : ChatDraftSendPort {
                    override fun sendDraft(target: ChatDraftInputTarget, expectedText: String, @Suppress("UNUSED_PARAMETER") onGestureResult: (com.freedom.core.accessibility.gesture.GestureExecutionResult) -> Unit): ChatDraftInputResult {
                        submissions += expectedText
                        f.text = ""
                        return ChatDraftInputResult(ChatDraftInputStatus.SEND_SUBMITTED)
                    }
                }, segments, ledger)
                f.modelOutput = """{"action":"REPLY","reason":"OK","draft":"第一\n第二"}"""
                assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
                f.drain()
                val first = ChatMessage("first-out", ChatMessageDirection.OUTGOING, ChatMessageType.TEXT,
                    "第一", ScreenRect(0, 10, 100, 30), DirectionEvidence.LAYOUT_ID_AND_HIERARCHY,
                    MessageContentQuality.VERIFIED)
                assertEquals(SendConfirmationResult.WAITING, f.coordinator.confirmSendResult(
                    f.batch.copy(messages = listOf(first), capturedAtMillis = 2L), f.snapshot))
                assertEquals(SendConfirmationResult.WAITING, f.coordinator.confirmSendResult(
                    f.batch.copy(messages = listOf(first), capturedAtMillis = 3L), f.snapshot))
                f.drain()
                assertEquals(listOf("第一", "第二"), submissions)
                val second = first.copy(id = "second-out", content = "第二")
                // Only corrupt the aggregate readback, not the individual receipt write/read.
                segments.requestReadProjection = corrupt
                assertEquals(SendConfirmationResult.WAITING, f.coordinator.confirmSendResult(
                    f.batch.copy(messages = listOf(first, second), capturedAtMillis = 4L), f.snapshot))
                assertTrue(f.coordinator.isConversationReturnBlocked)
                assertNull(f.coordinator.consumeConfirmedSendId())
                assertNotEquals(ReplyTaskStatus.SENT, ledger.records.values.single().status)
                assertEquals(0, f.logs.count { it.contains("eventType=MESSAGE_SEND_COMPLETED") })
                assertTrue(f.logs.any { it.contains("SEND_RECEIPTS_ALL_VERIFY result=FAILED") })
                assertEquals(listOf("第一", "第二"), submissions)
                // Transient readback inconsistency must not force another input or gesture.
                segments.requestReadProjection = null
                assertEquals(SendConfirmationResult.CONFIRMED, f.coordinator.confirmSendResult(
                    f.batch.copy(messages = listOf(first, second), capturedAtMillis = 5L), f.snapshot))
                assertEquals(ReplyTaskStatus.SENT, ledger.records.values.single().status)
                assertNotNull(f.coordinator.consumeConfirmedSendId())
                assertNull(f.coordinator.consumeConfirmedSendId())
                assertEquals(1, f.logs.count { it.contains("eventType=MESSAGE_SEND_COMPLETED") })
                assertEquals(listOf("第一", "第二"), submissions)
            }
        }

        fun recoveredDuplicateReceiptGroupCannotConfirmOriginalVisit() {
            for (fault in listOf("duplicate", "missing-time", "wrong-owner", "missing-lease", "none")) {
                val segments = SegmentLedger()
                val tasks = TaskLedger()
                val f = Fixture(segmentRepository = segments, taskRepository = tasks)
                if (fault != "missing-lease") f.activatePrivateHistory()
                val ownerKey = "a".repeat(64)
                val conversation = requireNotNull(f.snapshot.conversationIdentityKey())
                val records = ReplySegmentTaskFactory.create("original-request", conversation,
                    listOf("first", "second"), 100L)
                records.forEach { record ->
                    segments.save(record.copy(status = ReplySegmentTaskStatus.SENT,
                        sentAt = if (fault == "missing-time") null else 110L + record.segmentIndex,
                        confirmationId = if (fault == "duplicate") "same-receipt" else "receipt-" + record.segmentIndex,
                        sendRequestKey = ownerKey))
                }
                tasks.save(ReplyTaskRecord(ownerKey, conversation, "original-logical-message", "revision",
                    ReplyTaskStatus.SENT, "original-request", 110L))
                val result = f.coordinator.confirmSendTransaction(f.batch, f.snapshot, 50L,
                    if (fault == "wrong-owner") "b".repeat(64) else ownerKey)
                assertEquals(if (fault != "none") SendConfirmationResult.UNKNOWN else SendConfirmationResult.CONFIRMED,
                    result.status)
                assertEquals(if (fault != "none") null else "receipt-1", result.finalSendConfirmationId)
                assertEquals(0, f.calls)
                assertTrue(f.inputWriteTargets.isEmpty())
            }
        }

        fun emptyModelOutputRetriesExactlyOnceAfterValidatedDelayAndThenWritesDraft() {
            val f = Fixture()
            f.emptyFailuresRemaining = 1
            assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
            assertEquals(1, f.calls)
            assertTrue(f.coordinator.isPending)
            assertTrue(f.coordinator.isConversationReturnBlocked)
            assertEquals("", f.text)
            assertTrue(f.inputWriteTargets.isEmpty())
            assertFalse(f.coordinator.isSendConfirmationPending)
            assertNull(f.coordinator.consumeConfirmedSendId())
            assertTrue(f.logs.any { it.contains("delayMs=2500") })
            assertTrue(f.requests.single().responseFormat is AiModelResponseFormat.JsonSchema)
            f.drain()
            assertEquals(2, f.calls)
            assertEquals("你好呀", f.text)
            assertTrue(f.coordinator.isConversationReturnBlocked)
        }

        fun emptyOutputRetryDoesNotCallModelAfterComposerChangedOrReset() {
            for (reset in listOf(false, true)) {
                val f = Fixture()
                f.emptyFailuresRemaining = 1
                assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
                if (reset) f.coordinator.resetForRuntimeReset() else f.text = "用户输入"
                f.drain()
                assertEquals(1, f.calls)
                assertEquals(if (reset) "" else "用户输入", f.text)
                assertTrue(f.inputWriteTargets.isEmpty())
                assertFalse(f.coordinator.isSendConfirmationPending)
                assertNull(f.coordinator.consumeConfirmedSendId())
            }
        }

        fun modelTransportFailureClosesLedgerAsRetryableAndAllowsFreshClaim() {
            val ledger = TaskLedger()
            val f = Fixture(taskRepository = ledger)
            f.fail = true
            assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
            f.drain()
            assertEquals(ReplyTaskStatus.FAILED_RETRYABLE, ledger.records.values.single().status)
            assertFalse(f.coordinator.isConversationReturnBlocked)
            assertEquals("？？？", f.text)
            f.text = ""
            f.now = 30_000L
            f.fail = false
            assertTrue(f.coordinator.generateVisibleDraft(f.batch.copy(capturedAtMillis = 2L), f.snapshot))
            f.drain()
            assertEquals(2, f.calls)
            assertEquals("你好呀", f.text)
        }

        fun staleModelCallbackAfterRunResetNeverWritesOrCreatesRetryProof() {
            val f = Fixture(taskRepository = TaskLedger())
            f.focusRejectionsRemaining = 1
            assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
            f.coordinator.resetForRuntimeReset()
            f.drain()
            assertEquals("", f.text)
            assertFalse(f.logs.any { it.contains("DRAFT_INPUT_CONFIRMED_EMPTY_RETRYABLE") })
        }

        fun exhaustedModelRetryCannotConfirmBeforeFreshOutgoingEvidence() {
            val submissions = mutableListOf<String>()
            val ledger = TaskLedger()
            val segments = SegmentLedger()
            lateinit var f: Fixture
            f = Fixture(object : ChatDraftSendPort {
                override fun sendDraft(target: ChatDraftInputTarget, expectedText: String, @Suppress("UNUSED_PARAMETER") onGestureResult: (com.freedom.core.accessibility.gesture.GestureExecutionResult) -> Unit): ChatDraftInputResult {
                    submissions += expectedText
                    f.text = ""
                    return ChatDraftInputResult(ChatDraftInputStatus.SEND_SUBMITTED)
                }
            }, segments, ledger)
            f.emptyFailuresRemaining = 2
            assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
            assertEquals(1, f.calls)
            assertTrue(f.coordinator.isConversationReturnBlocked)
            assertTrue(f.inputWriteTargets.isEmpty())
            assertTrue(submissions.isEmpty())
            assertNull(f.coordinator.consumeConfirmedSendId())
            f.drain()
            // Current contract: one retry, then the existing verified local fallback.
            assertEquals(2, f.calls)
            assertEquals(listOf("？？？"), submissions)
            assertEquals(ReplyTaskStatus.SENT_UNCONFIRMED, ledger.records.values.single().status)
            assertEquals(ReplySegmentTaskStatus.SENT_UNCONFIRMED, segments.records.values.single().status)
            assertTrue(f.coordinator.isConversationReturnBlocked)
            assertNull(f.coordinator.consumeConfirmedSendId())
            assertTrue(f.noSendTerminals.isEmpty())
            assertEquals(0, f.logs.count { it.contains("eventType=MESSAGE_SEND_COMPLETED") })
            val outgoing = ChatMessage("confirmed-fallback", ChatMessageDirection.OUTGOING, ChatMessageType.TEXT,
                "？？？", ScreenRect(0, 10, 100, 30), DirectionEvidence.LAYOUT_ID_AND_HIERARCHY,
                MessageContentQuality.VERIFIED)
            assertEquals(SendConfirmationResult.CONFIRMED,
                f.coordinator.confirmSendResult(f.batch.copy(messages = listOf(outgoing), capturedAtMillis = 2L), f.snapshot))
            assertEquals(ReplyTaskStatus.SENT, ledger.records.values.single().status)
            assertEquals(ReplySegmentTaskStatus.SENT, segments.records.values.single().status)
            assertNotNull(f.coordinator.consumeConfirmedSendId())
            assertNull(f.coordinator.consumeConfirmedSendId())
            assertEquals(1, f.logs.count { it.contains("eventType=MESSAGE_SEND_COMPLETED") })

            // A rejected durable preparation cannot become a draft or send.
            val rejectedLedger = TaskLedger().apply { rejectModelCompleted = true }
            val blocked = Fixture(object : ChatDraftSendPort {
                override fun sendDraft(target: ChatDraftInputTarget, expectedText: String, @Suppress("UNUSED_PARAMETER") onGestureResult: (com.freedom.core.accessibility.gesture.GestureExecutionResult) -> Unit): ChatDraftInputResult {
                    submissions += expectedText
                    return ChatDraftInputResult(ChatDraftInputStatus.SEND_SUBMITTED)
                }
            }, SegmentLedger(), rejectedLedger)
            blocked.emptyFailuresRemaining = 2
            assertTrue(blocked.coordinator.generateVisibleDraft(blocked.batch, blocked.snapshot))
            blocked.drain()
            assertEquals(2, blocked.calls)
            assertTrue(blocked.inputWriteTargets.isEmpty())
            assertEquals("", blocked.text)
            assertEquals(listOf("？？？"), submissions)
            assertFalse(blocked.coordinator.isSendConfirmationPending)
            assertNull(blocked.coordinator.consumeConfirmedSendId())
            assertEquals(ReplyTaskStatus.FAILED_RETRYABLE, rejectedLedger.records.values.single().status)
            assertFalse(blocked.coordinator.isConversationReturnBlocked)
            assertFalse(blocked.coordinator.isPending)
            // Only the definitely unsent failed preparation is reclaimable, not a
            // submitted/unknown send. Restore persistence and use fresh evidence.
            rejectedLedger.rejectModelCompleted = false
            blocked.now = 30_000L
            blocked.modelOutput = """{"action":"REPLY","reason":"OK","draft":"你好呀"}"""
            assertTrue(blocked.coordinator.generateVisibleDraft(
                blocked.batch.copy(capturedAtMillis = 2L), blocked.snapshot))
            blocked.drain()
            assertEquals(3, blocked.calls)
            assertEquals(listOf("？？？", "你好呀"), submissions)
            assertTrue(blocked.coordinator.isSendConfirmationPending)
            assertNull(blocked.coordinator.consumeConfirmedSendId())
        }

        private class Fixture(
            private val sendPort: ChatDraftSendPort? = null,
            private val segmentRepository: ReplySegmentTaskRepository? = null,
            private val taskRepository: ReplyTaskRepository? = null,
            private val policyRegistry: PolicyRegistry = AiReplyPolicyRegistry
        ) {
            val tasks = mutableListOf<() -> Unit>()
            val scheduledDelays = mutableListOf<Long>()
            val requests = mutableListOf<AiModelRequest>()
            val decisionRequests = mutableListOf<ModelDecisionRequest>()
            var configuredProvider = AiModelServiceProvider.DEEPSEEK
            var active = true
            var consent = true
            var text = ""
            val inputWriteTargets = mutableListOf<ChatDraftInputTarget>()
            val logs = mutableListOf<String>()
            val preSendFailures = mutableListOf<AiReplyPreSendModelFailure>()
            val noSendTerminals = mutableListOf<AiReplyModelNoSendTerminal>()
            var completionObservationRequests = 0
            var capturedPrivateOutgoingKeys: Set<String>? = null
            var configuredModelName = "test"
            var modelOutput = """{"action":"REPLY","reason":"OK","draft":"你好呀"}"""
            var calls = 0
            var fail = false
            var focusRejectionsRemaining = 0
            var emptyFailuresRemaining = 0
            var emptyFinishReason: String? = "stop"
            var now = 0L
            private val historyTaskOwner = TaskCoordinator(UiOperationOwnershipCoordinator())
            private var historyLease: TaskLease? = null
            fun activatePrivateHistory() {
                historyLease = requireNotNull(historyTaskOwner.tryAcquire(AiDecisionTaskIds.PRIVATE_MESSAGES, 1L))
            }
            val window = WindowRef("pkg", "activity", 7, 21)
            val snapshot = ChatPageSnapshot("pkg", "activity", ChatPageKind.CHAT_DETAIL_CANDIDATE,
                10, 1, 1, 1, 1, false, NodeTarget(window, NodePath(listOf(1))),
                NodeTarget(window, NodePath(listOf(2))), chatTitleText = "与测试对话", windowGeneration = 7)
            val batch = ChatMessageBatch(MessageReadStatus.SUCCESS,
                "pkg|21|7|conversation=${snapshot.conversationIdentityKey()}",
                listOf(ChatMessage("id", ChatMessageDirection.INCOMING, ChatMessageType.TEXT, "你好",
                    ScreenRect(0, 10, 100, 30), DirectionEvidence.LAYOUT_ID_AND_HIERARCHY,
                    MessageContentQuality.VERIFIED)), 1, 1, false, 1L,
                completeTailRowBounds = ScreenRect(0, 10, 100, 30))
            val coordinator = AiReplyDraftCoordinator(
                configurationRepository = object : AiModelConfigurationRepository {
                    override fun load() = AiModelConfiguration(apiBaseUrl = "https://example.com/v1", modelName = configuredModelName,
                        apiKey = "test", provider = configuredProvider)
                    override fun save(configuration: AiModelConfiguration) = Unit
                    override fun clearApiKey() = Unit
                },
                cloudConsent = AiModelCloudConsent { consent },
                personalizationRepository = object : AiReplyPersonalizationRepository {
                    override fun load() = AiReplyPersonalization()
                    override fun save(personalization: AiReplyPersonalization) = Unit
                },
                inputPort = object : ChatDraftInputPort {
                    override fun writeDraft(target: ChatDraftInputTarget, expectedText: String, text: String): ChatDraftInputResult {
                        if (this@Fixture.text != expectedText) return ChatDraftInputResult(ChatDraftInputStatus.INPUT_NOT_EMPTY)
                        if (focusRejectionsRemaining > 0) {
                            focusRejectionsRemaining--
                            return ChatDraftInputResult(ChatDraftInputStatus.ACTION_REJECTED, "INPUT_FOCUS_REJECTED")
                        }
                        this@Fixture.inputWriteTargets.add(target)
                        this@Fixture.text = text
                        return ChatDraftInputResult(ChatDraftInputStatus.WRITTEN)
                    }
                    override fun verifyDraft(target: ChatDraftInputTarget, text: String) = ChatDraftInputResult(
                        if (this@Fixture.text == text) ChatDraftInputStatus.VERIFIED else ChatDraftInputStatus.TEXT_MISMATCH)
                },
                scheduler = object : TaskScheduler {
                    override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask {
                        scheduledDelays.add(delayMillis)
                        tasks.add(task)
                        return ScheduledTask { tasks.remove(task) }
                    }
                },
                isAiReplyActive = { active }, onLog = { logs.add(it) },
                createGateway = { EngineBackedAiDecisionGateway(object : AiModelProvider {
                    override fun generate(request: AiModelRequest): AiModelResult {
                        calls++
                        requests.add(request)
                        if (fail) error("simulated transport failure")
                        if (emptyFailuresRemaining > 0) {
                            emptyFailuresRemaining--
                            throw AiModelEmptyOutputException("BLANK", emptyFinishReason, 10, 0)
                        }
                        return AiModelResult(modelOutput, "fake", "fake", TokenUsage(10, 20), "stop")
                    }
                }, AiModelCloudConsent { consent }).let { gateway ->
                    object : AiDecisionGateway {
                        override fun decide(request: ModelDecisionRequest): ModelDecisionOutcome {
                            decisionRequests.add(request)
                            return gateway.decide(request)
                        }
                    }
                } }, backgroundExecutor = Executor { it.run() }, nowMillis = { now }, chooseRandomInt = { min, _ -> min },
                sendPort = sendPort,
                replySegmentTaskRepository = segmentRepository,
                replyTaskRepository = taskRepository,
                captureTaskLease = { historyLease },
                onPreSendModelFailure = { preSendFailures.add(it) },
                onModelNoSendTerminal = { noSendTerminals.add(it) },
                policyRegistry = policyRegistry,
                onSendConfirmationObservationRequested = { completionObservationRequests++ },
                capturePreSendOutgoingKeys = { origin, _ -> if (origin == ReplyOriginPolicy.ORIGINAL_VISIT_LINK) capturedPrivateOutgoingKeys else null })
            fun drain() { while (tasks.isNotEmpty()) tasks.removeAt(0).invoke() }
            fun step() { assertTrue("Expected a scheduled task", tasks.isNotEmpty()); tasks.removeAt(0).invoke() }
        }

        private class SegmentLedger : ReplySegmentTaskRepository {
            val records = linkedMapOf<String, ReplySegmentTaskRecord>()
            var failUnknownUpdate = false
            var requestReadProjection: ((List<ReplySegmentTaskRecord>) -> List<ReplySegmentTaskRecord>)? = null
            override fun find(taskId: String) = records[taskId]
            override fun findByRequest(requestId: String): List<ReplySegmentTaskRecord> {
                val selected = records.values.filter { it.requestId == requestId }
                return requestReadProjection?.invoke(selected) ?: selected
            }
            override fun findByConversation(conversationKey: String) = records.values.filter { it.conversationKey == conversationKey }
            override fun save(record: ReplySegmentTaskRecord) { records[record.taskId] = record }
            override fun update(record: ReplySegmentTaskRecord): Boolean {
                if (failUnknownUpdate && record.status == ReplySegmentTaskStatus.UNKNOWN) error("journal temporarily unavailable")
                val before = records[record.taskId] ?: return false
                if (!ReplySegmentTaskTransitions.isAllowed(before.status, record.status)) return false
                records[record.taskId] = record
                return true
            }
        }

        private class TaskLedger : ReplyTaskRepository {
            var rejectModelCompleted = false
            val records = linkedMapOf<String, ReplyTaskRecord>()
            override fun find(requestKey: String) = records[requestKey]
            override fun save(record: ReplyTaskRecord) { records[record.requestKey] = record }
            override fun tryClaim(record: ReplyTaskRecord, requestTimeoutMillis: Long): Boolean {
                val previous = records[record.requestKey]
                if (previous != null && previous.status != ReplyTaskStatus.FAILED_RETRYABLE) return false
                records[record.requestKey] = record
                return true
            }
            override fun updateStatus(requestKey: String, requestId: String, status: ReplyTaskStatus, updatedAtMillis: Long): Boolean {
                val before = records[requestKey] ?: return false
                if (rejectModelCompleted && status == ReplyTaskStatus.MODEL_COMPLETED) return false
                if (before.requestId != requestId || !ReplyTaskStatusTransitions.isAllowed(before.status, status)) return false
                records[requestKey] = before.copy(status = status, updatedAtMillis = updatedAtMillis)
                return true
            }
        }

        private fun traceField(log: String, field: String): String =
            log.substringAfter("$field=").substringBefore("；")

        fun multiMessageTraceCompletesOnlyAfterBothSegmentsAreConfirmed() {
            val segments = SegmentLedger()
            lateinit var f: Fixture
            f = Fixture(object : ChatDraftSendPort {
                override fun sendDraft(target: ChatDraftInputTarget, expectedText: String, @Suppress("UNUSED_PARAMETER") onGestureResult: (com.freedom.core.accessibility.gesture.GestureExecutionResult) -> Unit): ChatDraftInputResult {
                    f.text = ""
                    return ChatDraftInputResult(ChatDraftInputStatus.SEND_SUBMITTED)
                }
            }, segments, TaskLedger())
            f.modelOutput = """{"action":"REPLY","reason":"OK","draft":"第一\n第二"}"""
            assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
            f.drain()
            val first = ChatMessage("first-out", ChatMessageDirection.OUTGOING, ChatMessageType.TEXT,
                "第一", ScreenRect(0, 10, 100, 30), DirectionEvidence.LAYOUT_ID_AND_HIERARCHY,
                MessageContentQuality.VERIFIED)
            assertEquals(SendConfirmationResult.WAITING,
                f.coordinator.confirmSendResult(f.batch.copy(messages = listOf(first), capturedAtMillis = 2L), f.snapshot))
            assertEquals(0, f.logs.count { it.contains("eventType=MESSAGE_SEND_COMPLETED") })
            assertEquals(SendConfirmationResult.WAITING, f.coordinator.confirmSendResult(
                f.batch.copy(messages = listOf(first), capturedAtMillis = 3L), f.snapshot))
            f.drain()
            val second = first.copy(id = "second-out", content = "第二")
            assertEquals(SendConfirmationResult.CONFIRMED, f.coordinator.confirmSendResult(
                f.batch.copy(messages = listOf(first, second), capturedAtMillis = 4L), f.snapshot))
            val events = f.logs.filter { it.startsWith("AI 消息发送链路：") }
            val submitted = events.filter { traceField(it, "eventType") == "MESSAGE_SEND_SUBMITTED" }
            val confirmed = events.filter { traceField(it, "eventType") == "MESSAGE_SEND_CONFIRMED" }
            assertEquals(listOf("0", "1"), submitted.map { traceField(it, "segmentIndex") })
            assertEquals(listOf("0", "1"), confirmed.map { traceField(it, "segmentIndex") })
            assertEquals(1, events.count { traceField(it, "eventType") == "MESSAGE_SEND_COMPLETED" })
            assertEquals(1, events.map { traceField(it, "requestId") }.distinct().size)
            assertTrue(events.all { traceField(it, "segmentCount") == "2" })
            assertEquals(listOf(ReplySegmentTaskStatus.SENT, ReplySegmentTaskStatus.SENT),
                segments.records.values.map { it.status })
        }

        fun unknownSendTraceNeverReportsOverallCompletionOrStartsNextSegment() {
            val sent = mutableListOf<String>()
            lateinit var f: Fixture
            f = Fixture(object : ChatDraftSendPort {
                override fun sendDraft(target: ChatDraftInputTarget, expectedText: String, @Suppress("UNUSED_PARAMETER") onGestureResult: (com.freedom.core.accessibility.gesture.GestureExecutionResult) -> Unit): ChatDraftInputResult {
                    sent += expectedText
                    f.text = ""
                    return ChatDraftInputResult(ChatDraftInputStatus.SEND_SUBMITTED)
                }
            }, SegmentLedger(), TaskLedger())
            f.modelOutput = """{"action":"REPLY","reason":"OK","draft":"先发\n再发"}"""
            assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
            f.drain()
            val noBubble = f.batch.copy(capturedAtMillis = 2L)
            assertEquals(SendConfirmationResult.WAITING, f.coordinator.confirmSendResult(noBubble, f.snapshot))
            assertEquals(SendConfirmationResult.UNKNOWN, f.coordinator.confirmSendResult(noBubble, f.snapshot))
            // Rechecking UNKNOWN must not invent a second send receipt or silently advance.
            assertEquals(SendConfirmationResult.UNKNOWN, f.coordinator.confirmSendResult(noBubble, f.snapshot))
            val events = f.logs.filter { it.startsWith("AI 消息发送链路：") }
            assertEquals(1, events.count { traceField(it, "eventType") == "MESSAGE_SEND_UNCERTAIN" })
            assertEquals(0, events.count { traceField(it, "eventType") == "MESSAGE_SEND_COMPLETED" })
            assertEquals(0, events.count { traceField(it, "eventType") == "MESSAGE_SEND_CONFIRMED" })
            assertEquals("UNKNOWN", traceField(events.last(), "sendStatus"))
            assertTrue(f.logs.any { it.contains("eventType=MODEL_REQUEST_FINISHED") &&
                it.contains("finalState=SUCCEEDED") })
            assertEquals(listOf("先发"), sent)
        }
    }

    @Test
    fun checkpointRecreationRetainsUncertainEffectAndRejectsStaleOrWrongContact() = LedgerCommitFixture().checkpointRecreationRetainsUncertainEffectAndRejectsStaleOrWrongContact()

    @Test
    fun failedSaveDoesNotPublishCountOrCheckpointProgress() = LedgerCommitFixture().failedSaveDoesNotPublishCountOrCheckpointProgress()

    private class LedgerCommitFixture {
        fun checkpointRecreationRetainsUncertainEffectAndRejectsStaleOrWrongContact() {
            val repository = InMemoryContactMessageLedgerRepository()
            val ledger = ContactMessageLedger(repository)
            ledger.recordSuccessfulSend("Contact A", "event-1", 1, 1)
            ledger.recordSuccessfulSend("Contact B", "event-1", 1, 1)
            val initial = requireNotNull(ledger.followUpCheckpoint("Contact A"))
            assertEquals(ContactFollowUpStep.IMAGE_OPEN_ALBUM, initial.step)
            assertFalse(ledger.updateFollowUpCheckpoint("Contact B", initial, ContactFollowUpStep.IMAGE_SEND, true))
            assertFalse(ledger.updateFollowUpCheckpoint("Contact A", initial, ContactFollowUpStep.INTERCEPTION_SWITCH, true))
            assertTrue(ledger.updateFollowUpCheckpoint("Contact A", initial, ContactFollowUpStep.IMAGE_SEND, true))

            val restored = ContactMessageLedger(repository)
            val unresolved = requireNotNull(restored.followUpCheckpoint("Contact A"))
            assertEquals(ContactFollowUpStep.IMAGE_SEND, unresolved.step)
            assertTrue(unresolved.reconciliationRequired)
            assertEquals(initial.revision + 1, unresolved.revision)
            assertFalse(restored.confirmImageSent("Contact A", initial))
            assertFalse(restored.confirmImageSent("Contact B", unresolved))
            assertTrue(restored.confirmImageSent("Contact A", unresolved))
            val next = requireNotNull(restored.followUpCheckpoint("Contact A"))
            assertEquals(ContactFollowUpStep.INTERCEPTION_OPEN_SETTINGS, next.step)
            assertFalse(restored.confirmInterceptionEnabled("Contact A", unresolved))
            assertTrue(restored.confirmInterceptionEnabled("Contact A", next))
            assertEquals(ContactPendingRecoveryAction.SEND_IMAGE, restored.pendingRecoveryAction("Contact B"))
        }

        fun failedSaveDoesNotPublishCountOrCheckpointProgress() {
            val delegate = InMemoryContactMessageLedgerRepository()
            var fail = true
            val repository = object : ContactMessageLedgerRepository by delegate {
                override fun save(entry: ContactMessageLedgerEntry) {
                    check(!fail)
                    delegate.save(entry)
                }
            }
            val ledger = ContactMessageLedger(repository)
            assertEquals(ContactSendRecordStatus.PERSISTENCE_FAILED,
                ledger.recordSuccessfulSend("Contact A", "event-1", 1, 1).status)
            assertEquals(0, ledger.successfulSendCount("Contact A"))
            assertEquals(null, ledger.followUpCheckpoint("Contact A"))
            fail = false
            assertEquals(ContactSendRecordStatus.RECORDED,
                ledger.recordSuccessfulSend("Contact A", "event-1", 1, 1).status)
            val checkpoint = requireNotNull(ledger.followUpCheckpoint("Contact A"))
            fail = true
            assertFalse(ledger.updateFollowUpCheckpoint("Contact A", checkpoint, ContactFollowUpStep.IMAGE_SEND, true))
            assertFalse(ledger.confirmImageSent("Contact A", checkpoint))
            assertEquals(checkpoint, ledger.followUpCheckpoint("Contact A"))
            assertEquals(checkpoint, ContactMessageLedger(repository).followUpCheckpoint("Contact A"))
        }
    }

    // Shared ownership and recovery boundaries are tested in their primary behavior responsibility.
    @Test
    fun staleTaskLeaseCannotTransferOrReleaseTheCurrentTask() = TaskLeaseFixture().staleTaskLeaseCannotTransferOrReleaseTheCurrentTask()

    @Test
    fun runGenerationBoundaryRevokesTaskAndUiLeaseBeforeAnyReplacementClaim() = TaskLeaseFixture().runGenerationBoundaryRevokesTaskAndUiLeaseBeforeAnyReplacementClaim()

    private class TaskLeaseFixture {
        fun staleTaskLeaseCannotTransferOrReleaseTheCurrentTask() {
            val coordinator = TaskCoordinator(UiOperationOwnershipCoordinator())
            val first = requireNotNull(coordinator.tryAcquire("account_browse", 2L))
            val second = requireNotNull(coordinator.transfer(first, "ai.private_messages"))

            assertNull(coordinator.transfer(first, "ai.received_greetings"))
            assertFalse(coordinator.release(first))
            assertTrue(coordinator.isCurrent(second))
            assertEquals("ai.private_messages", coordinator.activeTaskId())
        }

        fun runGenerationBoundaryRevokesTaskAndUiLeaseBeforeAnyReplacementClaim() {
            val uiOwnership = UiOperationOwnershipCoordinator()
            val coordinator = TaskCoordinator(uiOwnership)
            val old = requireNotNull(coordinator.tryAcquire("AI_REPLY_PRIVATE_MESSAGES", 4L))

            coordinator.advanceRunGeneration(5L)

            assertNull(coordinator.activeTaskId())
            assertNull(coordinator.currentLease())
            assertNull(uiOwnership.currentOwnerId())
            assertFalse(coordinator.isCurrent(old))
            assertFalse(coordinator.release(old))
            assertNull(coordinator.tryAcquire("ACCOUNT_BROWSE", 4L))

            val fresh = requireNotNull(coordinator.tryAcquire("ACCOUNT_BROWSE", 5L))
            assertTrue(coordinator.isCurrent(fresh))
            assertEquals("ACCOUNT_BROWSE", uiOwnership.currentOwnerId())
        }
    }

    @Test
    fun directAndBoundWritesRejectPageRevisionChangedDuringFinalValidation() = FinalWriteAuthorizationFixture().directAndBoundWritesRejectPageRevisionChangedDuringFinalValidation()

    @Test
    fun oldGreetingDraftLeaseCannotWriteAfterTaskHandoffEvenWhenNewOwnerIsAuthorized() = FinalWriteAuthorizationFixture().oldGreetingDraftLeaseCannotWriteAfterTaskHandoffEvenWhenNewOwnerIsAuthorized()

    private class FinalWriteAuthorizationFixture {
        fun directAndBoundWritesRejectPageRevisionChangedDuringFinalValidation() {
            val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
            val generation = 41L
            val lease = requireNotNull(tasks.tryAcquire("AI_REPLY_PRIVATE_MESSAGES", generation))
            val ready = PageRuntimeSessionState(generation, lease.taskId, RunMode.AI_REPLY,
                PageRuntimeLifecycle.READY, 1L)
            var reads = 0
            var writes = 0
            val gate = UiWriteAuthorization(tasks, { generation }, { RunMode.AI_REPLY }, {
                if (++reads == 1) ready else ready.copy(routeRevision = 2L)
            })
            assertNull(gate.withAuthorizedWrite(UiWriteScope.AUTONOMOUS_GESTURE) { ++writes })
            reads = 0
            assertNull(gate.withBoundAuthorizedWrite(UiWriteScope.AI_COMPOSER, lease) { ++writes })
            assertEquals(0, writes)

            val held = UiWriteAuthorization(tasks, { generation }, { RunMode.AI_REPLY }, {
                ready.copy(lifecycle = PageRuntimeLifecycle.UNCLASSIFIED)
            })
            assertFalse(held.permits(UiWriteScope.AUTONOMOUS_GESTURE))
            assertFalse(held.permitsBound(UiWriteScope.AI_COMPOSER, lease))
            assertNull(held.withAuthorizedWrite(UiWriteScope.AUTONOMOUS_GESTURE) { ++writes })
            assertNull(held.withBoundAuthorizedWrite(UiWriteScope.AI_COMPOSER, lease) { ++writes })
            assertEquals(0, writes)
        }

        fun oldGreetingDraftLeaseCannotWriteAfterTaskHandoffEvenWhenNewOwnerIsAuthorized() {
            val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
            val gate = UiWriteAuthorization(tasks, { 30L }, { RunMode.AI_REPLY })
            val privateLease = requireNotNull(tasks.tryAcquire("AI_REPLY_PRIVATE_MESSAGES", 30L))
            val firstGreetingLease = requireNotNull(tasks.transfer(privateLease, "AI_REPLY_RECEIVED_GREETINGS"))
            var actions = 0
            assertEquals(1, gate.withBoundAuthorizedWrite(UiWriteScope.VERIFIED_GREETING_COMPOSER, firstGreetingLease) { ++actions })
            val nextPrivateLease = requireNotNull(tasks.transfer(firstGreetingLease, "AI_REPLY_PRIVATE_MESSAGES"))
            assertNull(gate.withBoundAuthorizedWrite(UiWriteScope.AI_COMPOSER, firstGreetingLease) { ++actions })
            assertNull(gate.withBoundAuthorizedWrite(UiWriteScope.VERIFIED_GREETING_COMPOSER, firstGreetingLease) { ++actions })
            assertTrue(gate.permitsBound(UiWriteScope.AI_COMPOSER, nextPrivateLease))
            val laterGreetingLease = requireNotNull(tasks.transfer(nextPrivateLease, "AI_REPLY_RECEIVED_GREETINGS"))
            assertNull(gate.withBoundAuthorizedWrite(UiWriteScope.VERIFIED_GREETING_COMPOSER, firstGreetingLease) { ++actions })
            assertEquals(2, gate.withBoundAuthorizedWrite(UiWriteScope.VERIFIED_GREETING_COMPOSER, laterGreetingLease) { ++actions })
            assertEquals(2, actions)
        }
    }

    @Test
    fun refusesAmbiguousDuplicateTargets() = FreshNodeFixture().refusesAmbiguousDuplicateTargets()

    @Test
    fun refusesRelocationWhenTheFreshSnapshotIsTruncated() = FreshNodeFixture().refusesRelocationWhenTheFreshSnapshotIsTruncated()

    @Test
    fun neverRelocatesAcrossWindowGenerations() = FreshNodeFixture().neverRelocatesAcrossWindowGenerations()

    private class FreshNodeFixture {
        private val window = WindowRef("com.example", "MainActivity", 12)

        fun refusesAmbiguousDuplicateTargets() {
            val original = tree(
                node(emptyList(), "Root", "root", childCount = 1),
                node(listOf(0), "Button", "dismiss", text = "Close", childCount = 0)
            )
            val target = NodeTreeIndex(original).targetFor(NodePath(listOf(0)))!!
            val refreshed = tree(
                node(emptyList(), "Root", "root", childCount = 2),
                node(listOf(0), "Button", "dismiss", text = "Close", childCount = 0),
                node(listOf(1), "Button", "dismiss", text = "Close", childCount = 0)
            )

            val result = NodeTargetResolver.resolve(target, refreshed)
            assertEquals(NodeTargetResolutionStatus.AMBIGUOUS, result.status)
            assertNull(result.resolvedPath)
            assertEquals(2, result.candidatePaths.size)
        }

        fun refusesRelocationWhenTheFreshSnapshotIsTruncated() {
            val original = tree(
                node(emptyList(), "Root", "root", childCount = 1),
                node(listOf(0), "Button", "dismiss", text = "Close", childCount = 0)
            )
            val target = NodeTreeIndex(original).targetFor(NodePath(listOf(0)))!!
            val refreshed = tree(
                node(emptyList(), "Root", "root", childCount = 2),
                node(listOf(0), "Button", "other", text = "Open", childCount = 0),
                node(listOf(1), "Button", "dismiss", text = "Close", childCount = 0),
                truncated = true
            )

            assertEquals(
                NodeTargetResolutionStatus.SNAPSHOT_TRUNCATED,
                NodeTargetResolver.resolve(target, refreshed).status
            )
        }

        fun neverRelocatesAcrossWindowGenerations() {
            val original = tree(
                node(emptyList(), "Root", "root", childCount = 1),
                node(listOf(0), "Button", "dismiss", text = "Close", childCount = 0)
            )
            val target = NodeTreeIndex(original).targetFor(NodePath(listOf(0)))!!
            val otherGeneration = AccessibilityTreeSnapshot(
                window = window.copy(generation = window.generation + 1),
                nodes = original.nodes,
                visitedNodeCount = original.visitedNodeCount,
                truncated = false
            )
            assertEquals(
                NodeTargetResolutionStatus.WINDOW_STALE,
                NodeTargetResolver.resolve(target, otherGeneration).status
            )
        }

        private fun tree(vararg nodes: AccessibilityNodeSnapshot, truncated: Boolean = false) =
            AccessibilityTreeSnapshot(
                window = window,
                nodes = nodes.toList(),
                visitedNodeCount = nodes.size,
                truncated = truncated,
                walkTruncated = truncated
            )

        private fun node(
            path: List<Int>,
            className: String,
            viewId: String,
            text: String? = null,
            childCount: Int
        ) = AccessibilityNodeSnapshot(
            path = NodePath(path),
            className = className,
            viewId = viewId,
            text = text,
            contentDescription = null,
            bounds = ScreenRect(0, 0, 20, 20),
            visible = true,
            enabled = true,
            checkable = false,
            checked = false,
            clickable = true,
            longClickable = false,
            scrollable = false,
            editable = false,
            selected = false,
            focused = false,
            childCount = childCount,
            windowId = 4
        )
    }
}

/** One synthetic foreign-window disturbance for all three golden entrances. The
 * platform evidence is injected; production owners must run their own callbacks.
 * A READY flag, a queued handle, or a recovery log alone can never satisfy progress. */
internal object GoldenExternalWindowInterference {
    const val REASON = "EXTERNAL_WINDOW_OBSCURED"
    const val PACKAGE = "com.android.systemui"

    fun obscured(page: ChatPageSnapshot): ChatPageSnapshot = page.copy(
        packageName = PACKAGE, activityClass = "ExternalWindow",
        pageKind = ChatPageKind.UNKNOWN, scannedNodeCount = 0,
        messageListCount = 0, editableInputCount = 0, sendActionCount = 0,
        messageRelatedViewIdCount = 0, chatTitleText = null,
        messageListTarget = null, inputFieldTarget = null,
        sessionListNavigationTarget = null, chatListCandidates = emptyList(),
        windowGeneration = page.windowGeneration + 1L
    )

    fun requireProgressAfterReady(
        owner: String, nextDelay: () -> Long?, runNext: () -> Unit, progressed: () -> Boolean
    ) {
        var elapsed = 0L
        var callbacks = 0
        while (!progressed()) {
            val delay = nextDelay()
            assertTrue("$owner: READY but original business has no scheduled successor",
                delay != null)
            val boundedDelay = requireNotNull(delay)
            assertTrue("$owner: invalid/unbounded recovery delay=$boundedDelay",
                boundedDelay in 0L..30_000L)
            elapsed += boundedDelay
            assertTrue("$owner: READY but original business did not resume within test budget",
                elapsed <= 120_000L && ++callbacks <= 128)
            runNext()
        }
        assertTrue("$owner: no actual original-business progress", progressed())
    }
}

internal object GoldenRuntimeFailureInjections {
        private fun requireSilentRecovery(
            runtime: AiReplyObservationRuntime, scheduler: SharedRuntimeTestScheduler, owner: String,
            progressed: () -> Boolean
        ) {
            // Simulate delivery of the production ModeRuntimePort recovery notice.
            // No target accessibility event or direct full inspection after READY.
            assertTrue("$owner did not accept recovered-route observation", runtime.requestPageRouteObservation())
            GoldenExternalWindowInterference.requireProgressAfterReady(
                owner, scheduler::shortestPendingDelay, scheduler::runNextShortestDelay, progressed)
        }

        fun verifySharedChatWindowAndIdentityEvidence() {
            val base = chatDetailSnapshot(6L).copy(windowGeneration = 6L)
            val pkg = base.packageName
            val list = requireNotNull(base.messageListTarget)
            val input = requireNotNull(base.inputFieldTarget)
            val oldKey = "${list.window.packageName}|${list.window.windowId}|${list.window.generation}|conversation=${base.conversationIdentityKey()}"
            assertEquals(oldKey, windowSessionKey(base))
            assertEquals(oldKey, verifyChatWindowEvidence(base, pkg)?.windowSessionKey)
            assertTrue(hasSameWindowSession(base, base))
            val foreignGeneration = base.copy(inputFieldTarget = input.copy(window = input.window.copy(generation = 7L)))
            val foreignWindow = base.copy(inputFieldTarget = input.copy(window = input.window.copy(windowId = 9)))
            val foreignPackage = base.copy(inputFieldTarget = input.copy(window = input.window.copy(packageName = "other")))
            val missingComposer = base.copy(inputFieldTarget = null)
            val missingTitle = base.copy(chatTitleText = null)
            val negativeId = base.copy(
                messageListTarget = list.copy(window = list.window.copy(windowId = -1)),
                inputFieldTarget = input.copy(window = input.window.copy(windowId = -1))
            )
            for (bad in listOf(foreignGeneration, foreignWindow, foreignPackage, missingComposer, missingTitle, negativeId)) {
                assertNull(collectChatWindowEvidence(bad))
                assertNull(verifyChatWindowEvidence(bad, pkg))
                assertFalse(hasSameWindowSession(base, bad))
                assertFalse(hasSameWindowSession(bad, base))
            }
            // Surface-only evidence retains its original meaning; it is not chat admission.
            assertTrue(chatSurfaceKey(missingTitle) != null)
            assertTrue(chatSurfaceKey(negativeId) != null)
            assertNull(chatSurfaceKey(foreignGeneration))
            assertNull(verifyChatWindowEvidence(base.copy(pageKind = ChatPageKind.NON_CHAT), pkg))
            assertNull(verifyChatWindowEvidence(base.copy(packageName = "other"), pkg))
            val otherContact = base.copy(chatTitleText = "与Different Contact对话")
            val newGeneration = chatDetailSnapshot(7L).copy(windowGeneration = 7L)
            assertFalse(hasSameWindowSession(base, otherContact))
            assertFalse(hasSameWindowSession(base, newGeneration))
            assertTrue(chatHeaderMatchMode(base, "Sample Contact") != null)
            assertNull(chatHeaderMatchMode(base, "Different Contact"))
            assertNull(verifiedPlatformContactId(null))
            val verified = ContactRowIdentity("snap", "row", "verified", ContactIdentityConfidence.PLATFORM_ID_VERIFIED)
            for (confidence in ContactIdentityConfidence.values()) {
                assertEquals(if (confidence == ContactIdentityConfidence.PLATFORM_ID_VERIFIED) "verified" else null,
                    verifiedPlatformContactId(verified.copy(confidence = confidence)))
            }
            assertNull(verifiedPlatformContactId(verified.copy(contactId = " ")))
            val batch = ChatMessageBatch(MessageReadStatus.SUCCESS, oldKey, emptyList(), 0, 0, false, 1L)
            assertTrue(matchesMessageReadBatchWindowEvidence(batch, oldKey))
            assertFalse(matchesMessageReadBatchWindowEvidence(batch, null))
            assertFalse(matchesMessageReadBatchWindowEvidence(batch.copy(windowSessionKey = "other"), oldKey))
            assertTrue(matchesMessageReadWindowEvidence(base, batch, base, oldKey))
            // A selected unread history search uses the exact canonical message-list window
            // and conversation title; a temporarily absent composer is irrelevant to this
            // read-only path and does not weaken the strict send/session evidence above.
            assertTrue(matchesMessageReadSearchWindowEvidence(missingComposer, batch, missingComposer))
            for (bad in listOf(foreignGeneration, foreignWindow, foreignPackage, missingTitle, negativeId)) {
                assertNull(searchChatWindowEvidence(bad))
            }
            assertFalse(matchesMessageReadSearchWindowEvidence(
                missingComposer, batch, missingComposer.copy(chatTitleText = "与Different Contact对话")))
            assertFalse(matchesMessageReadSearchWindowEvidence(
                missingComposer, batch, missingComposer.copy(windowGeneration = 7L)))
            assertFalse(matchesMessageReadSearchWindowEvidence(
                missingComposer, batch.copy(windowSessionKey = "other-window"), missingComposer))
            assertFalse(matchesMessageReadWindowEvidence(base, batch, newGeneration, oldKey))
            assertFalse(matchesMessageReadWindowEvidence(base, batch, otherContact, oldKey))
        }

        fun verifyGreetingAdmissionAndStaleSourceRejectReadWithoutBusinessCredit() {
            for (defect in listOf("ROW", "IDENTITY", "HEADER", "WINDOW")) {
                val scheduler = SharedRuntimeTestScheduler()
                val port = greetingDraftTestPort().apply { deferNextStructureRead = true }
                val logs = ArrayList<String>()
                val runtime = greetingRuntimeFixture(scheduler, port, logs, { false })
                val flow = activateGreetingTestFlow(runtime)
                when (defect) {
                    "ROW" -> port.receivedGreetingsRowKeyHash = null
                    "IDENTITY" -> port.receivedGreetingsContactIdentity =
                        requireNotNull(port.receivedGreetingsContactIdentity).copy(
                            confidence = ContactIdentityConfidence.DISPLAY_NAME_PROVISIONAL)
                    "HEADER" -> port.page = port.page.copy(chatTitleText = "与Different Contact对话")
                    "WINDOW" -> {
                        val composer = requireNotNull(port.page.inputFieldTarget)
                        port.page = port.page.copy(inputFieldTarget = composer.copy(
                            window = composer.window.copy(generation = composer.window.generation + 1)))
                    }
                }
                readGreetingTestMessages(runtime, port.page)
                assertNull(flow.greetingChatBinding)
                assertFalse(port.hasDeferredStructureRead())
                assertEquals(0, port.messageReads)
                assertEquals(0, port.ocrAsyncReadRequests)
                assertEquals(0, port.greetingDetailSuccessfulCompletions)
                assertTrue(logs.any { it.contains("GREETING_CHAT_BINDING_REJECTED") })
            }
            val scheduler = SharedRuntimeTestScheduler()
            val port = greetingDraftTestPort().apply { deferNextStructureRead = true }
            val logs = ArrayList<String>()
            var drafts = 0
            val runtime = greetingRuntimeFixture(scheduler, port, logs, { drafts++; false })
            val flow = activateGreetingTestFlow(runtime)
            readGreetingTestMessages(runtime, port.page)
            assertTrue(flow.greetingChatBinding != null)
            assertTrue(port.hasDeferredStructureRead())
            port.receivedGreetingsRowKeyHash = "different-source-row"
            port.completeDeferredStructureRead()
            scheduler.drainImmediateTasks()
            assertEquals(0, drafts)
            assertEquals(0, port.persistedChatSamples)
            assertEquals(0, port.greetingDetailSuccessfulCompletions)
            assertEquals(0, port.greetingSendJournalWrites)
            assertTrue(logs.any { it.contains("GREETING_CHAT_READ_REJECTED reason=GREETING_ROW_CHANGED") })
        }

        fun verifySharedSendEvidenceProjectionAndStateClassification() {
            val row = ChatMessage("row", ChatMessageDirection.OUTGOING, ChatMessageType.TEXT,
                "old content", ScreenRect(0, 10, 100, 30),
                DirectionEvidence.LAYOUT_ID_AND_HIERARCHY, MessageContentQuality.VERIFIED,
                logicalMessageId = "stable-row", contentRevision = "r1")
            val changed = row.copy(id = "row-recreated", contentRevision = "r2")
            val other = row.copy(id = "other", logicalMessageId = "other-row",
                contentQuality = MessageContentQuality.UNVERIFIED)
            val batch = ChatMessageBatch(MessageReadStatus.SUCCESS, "window-session",
                listOf(row, row.copy(id = "same-logical"), changed, other,
                    row.copy(direction = ChatMessageDirection.INCOMING),
                    row.copy(direction = ChatMessageDirection.UNKNOWN)), 6, 6, false, 1L)
            val expected = linkedSetOf("stable-row|r1", "stable-row|r2", "other-row|r1")
            assertEquals("stable-row|r1", sendMessageEvidenceKey(row.stableLogicalMessageId, row.effectiveContentRevision))
            assertEquals(expected, outgoingSendEvidenceKeys(batch))
            assertEquals(expected.toList(), outgoingSendEvidenceKeys(batch).toList())
            assertEquals(expected, captureOutgoingSendEvidenceKeys(batch, "window-session"))
            assertNull(captureOutgoingSendEvidenceKeys(null, "window-session"))
            assertNull(captureOutgoingSendEvidenceKeys(batch, "other-window"))
            assertEquals(emptySet<String>(), captureOutgoingSendEvidenceKeys(
                batch.copy(messages = emptyList()), "window-session"))
            for (status in ReplySegmentTaskStatus.values()) {
                val uncertain = status in setOf(ReplySegmentTaskStatus.SENDING,
                    ReplySegmentTaskStatus.SENT_UNCONFIRMED, ReplySegmentTaskStatus.UNKNOWN)
                assertEquals(uncertain, status.requiresReadOnlySendVerification)
                assertEquals(uncertain || status == ReplySegmentTaskStatus.SENT, status.hasStartedSend)
            }
        }

        fun verifyDraftSegmentationBoundaries() {
            val matcher = java.util.regex.Pattern.compile("\\X")
            fun graphemes(value: String): List<String> {
                val matches = matcher.matcher(value)
                val result = mutableListOf<String>()
                while (matches.find()) result += matches.group()
                return result
            }
            val samples = listOf(
                listOf("你", "好", "呀", "今", "天", "见"),
                listOf("e\u0301", "👩‍👩‍👧‍👦", "👍🏽", "🇨🇳", "✈️", "1️⃣"),
                listOf("a", "\r\n", "b", "c", "d"),
                listOf("a", "b"), listOf("a", "b", "c"),
                listOf("👩🏽‍💻"), listOf("e\u0301"), listOf("🇨🇳")
            )
            for (units in samples) {
                val message = units.joinToString("")
                assertEquals(units, graphemes(message))
                for (choice in 0..2) {
                    val chunks = DraftSegments.split(message) { min, max ->
                        assertTrue(min <= max)
                        (min + choice).coerceAtMost(max)
                    }
                    assertEquals(message, chunks.joinToString(""))
                    assertEquals(units, chunks.flatMap(::graphemes))
                    assertTrue(chunks.all { graphemes(it).size in 1..3 })
                    assertEquals(units.size == 1, chunks.size == 1)
                }
            }
            val plain = "abcdefghijk"
            assertEquals(1, DraftSegments.split(plain) { min, _ -> min }.first().length)
            assertEquals(2, DraftSegments.split(plain) { min, max -> (min + 1).coerceAtMost(max) }.first().length)
            assertEquals(3, DraftSegments.split(plain) { _, max -> max }.first().length)
            for (choice in 0..2) {
                assertEquals("ab，", DraftSegments.split("ab，cdef") { min, max ->
                    (min + choice).coerceAtMost(max)
                }.first())
                assertEquals("go", DraftSegments.split("go cat") { min, _ -> min }.first())
                // A word longer than three clusters must still respect the hard bound.
                assertTrue(DraftSegments.split("abcdefgh") { _, max -> max }.all { it.length <= 3 })
            }
            var draws = 0
            assertEquals(listOf("👍🏽"), DraftSegments.split("👍🏽") { _, _ -> draws++; 0 })
            assertEquals(0, draws)
        }

        private class HistoricalSegmentRuntimeFixture(
            val page: ChatPageSnapshot,
            val requestKey: String,
            val createdAt: Long,
            taskId: String,
            tasks: TaskCoordinator,
            val greetingSource: GreetingReplySource?,
            private val writeAllowed: () -> Boolean
        ) {
            private fun hash(value: String) = java.security.MessageDigest.getInstance("SHA-256")
                .digest(value.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
            private val requestId = "historical-runtime-request"
            private val conversation = requireNotNull(page.conversationIdentityKey())
            private val windowKey = requireNotNull(windowSessionKey(page))
            private val firstText = "已确认第一段"
            private val secondText = "剩余第二段"
            val first = ReplySegmentTaskFactory.create(requestId, conversation, listOf(firstText, secondText), createdAt)
                .first().copy(status = ReplySegmentTaskStatus.SENT, sentAt = createdAt + 1L,
                    confirmationId = "historical-first-receipt", sendAttemptStartedAt = createdAt,
                    sendWindowSessionKey = windowKey, sendChatTitleHash = hash(page.chatTitleText.orEmpty().trim()
                        .replace(Regex("\\s+"), " ")), sendRequestKey = requestKey)
            private val second = ReplySegmentTaskFactory.create(requestId, conversation,
                listOf(firstText, secondText), createdAt)[1]
            val segments = linkedMapOf(first.taskId to first, second.taskId to second)
            var owner = ReplyTaskRecord(requestKey, conversation, "original-incoming", "original-revision",
                ReplyTaskStatus.SENT_UNCONFIRMED, requestId, createdAt + 1L, createdAtMillis = createdAt,
                originTaskId = taskId, greetingSourceHash = greetingSource?.let {
                    hash("greeting:${it.rowKeyHash.length}:${it.rowKeyHash}:${it.platformContactId.length}:${it.platformContactId}")
                }.orEmpty())
                private set
            private val requestRepository = object : ReplyTaskRepository {
                override fun find(requestKey: String) = owner.takeIf { it.requestKey == requestKey }
                override fun save(record: ReplyTaskRecord) { owner = record }
                override fun tryClaim(record: ReplyTaskRecord, requestTimeoutMillis: Long): Boolean =
                    error("History continuation must not claim a new model request")
                override fun updateStatus(requestKey: String, requestId: String, status: ReplyTaskStatus,
                                          updatedAtMillis: Long): Boolean {
                    if (owner.requestKey != requestKey || owner.requestId != requestId ||
                        !ReplyTaskStatusTransitions.isAllowed(owner.status, status)) return false
                    owner = owner.copy(status = status, updatedAtMillis = updatedAtMillis)
                    return true
                }
            }
            private val segmentRepository = object : ReplySegmentTaskRepository {
                override fun find(taskId: String) = segments[taskId]
                override fun findByRequest(requestId: String) = segments.values.filter { it.requestId == requestId }
                override fun findByConversation(conversationKey: String) =
                    segments.values.filter { it.conversationKey == conversationKey }
                override fun save(record: ReplySegmentTaskRecord) {
                    error("History continuation must not replace the original queue")
                }
                override fun update(record: ReplySegmentTaskRecord): Boolean {
                    val previous = segments[record.taskId] ?: return false
                    if (!ReplySegmentTaskTransitions.isAllowed(previous.status, record.status)) return false
                    segments[record.taskId] = record
                    return true
                }
            }
            val scheduler = SharedRuntimeTestScheduler()
            val diagnostics = mutableListOf<RunDiagnosticInput>()
            val sent = mutableListOf<String>()
            val writes = mutableListOf<String>()
            var composer = ""
            private val originalOutgoing = ChatMessage("historical-first-outgoing", ChatMessageDirection.OUTGOING,
                ChatMessageType.TEXT, firstText, ScreenRect(20, 10, 200, 40),
                DirectionEvidence.LAYOUT_ID_AND_HIERARCHY, MessageContentQuality.VERIFIED)
            fun batch(offset: Long = 10L, includeSecond: Boolean = false): ChatMessageBatch {
                val messages = if (includeSecond) listOf(originalOutgoing, originalOutgoing.copy(
                    id = "historical-second-outgoing", content = secondText, bounds = ScreenRect(20, 50, 200, 80)))
                else listOf(originalOutgoing)
                return ChatMessageBatch(MessageReadStatus.SUCCESS, windowKey, messages, messages.size,
                    messages.size, false, createdAt + offset, completeTailRowBounds = messages.last().bounds)
            }
            private val originalLease = requireNotNull(tasks.currentLease())
            val draft = AiReplyDraftCoordinator(
                configurationRepository = object : AiModelConfigurationRepository {
                    override fun load() = error("Historical recovery must not load model configuration")
                    override fun save(configuration: AiModelConfiguration) = Unit
                    override fun clearApiKey() = Unit
                },
                cloudConsent = AiModelCloudConsent { true },
                personalizationRepository = object : AiReplyPersonalizationRepository {
                    override fun load() = AiReplyPersonalization()
                    override fun save(personalization: AiReplyPersonalization) = Unit
                },
                inputPort = object : ChatDraftInputPort {
                    override fun writeDraft(target: ChatDraftInputTarget, expectedText: String, text: String): ChatDraftInputResult {
                        assertTrue(writeAllowed())
                        assertEquals(originalLease, target.taskLease)
                        assertEquals(composer, expectedText)
                        composer = text
                        writes += text
                        return ChatDraftInputResult(ChatDraftInputStatus.WRITTEN)
                    }
                    override fun verifyDraft(target: ChatDraftInputTarget, text: String): ChatDraftInputResult =
                        ChatDraftInputResult(if (composer == text) ChatDraftInputStatus.VERIFIED
                            else ChatDraftInputStatus.TEXT_MISMATCH)
                },
                scheduler = scheduler, isAiReplyActive = { true }, onLog = {},
                createGateway = { error("Historical recovery must not request a model") },
                backgroundExecutor = Executor { it.run() }, nowMillis = { createdAt + 2L },
                chooseRandomInt = { min, _ -> min }, replyTaskRepository = requestRepository,
                replySegmentTaskRepository = segmentRepository, captureTaskLease = tasks::currentLease,
                sendPort = object : ChatDraftSendPort {
                    override fun sendDraft(target: ChatDraftInputTarget, expectedText: String, @Suppress("UNUSED_PARAMETER") onGestureResult: (com.freedom.core.accessibility.gesture.GestureExecutionResult) -> Unit): ChatDraftInputResult {
                        assertTrue(writeAllowed())
                        assertEquals(originalLease, target.taskLease)
                        assertEquals(secondText, expectedText)
                        assertEquals(secondText, composer)
                        sent += expectedText
                        return ChatDraftInputResult(ChatDraftInputStatus.SEND_SUBMITTED)
                    }
                },
                capturePreSendOutgoingKeys = { _, _ -> outgoingSendEvidenceKeys(batch()) },
                onDiagnosticLog = { diagnostics.add(it) }
            )

            fun assertNotSent() {
                assertEquals(first, segments[first.taskId])
                assertEquals(second, segments[second.taskId])
                assertEquals(ReplyTaskStatus.SENT_UNCONFIRMED, owner.status)
                assertTrue(sent.isEmpty())
                assertTrue(writes.isEmpty())
            }

            fun continueThroughRuntime(runtime: AiReplyObservationRuntime, original: ChatPageSnapshot) {
                assertTrue(draft.isSendConfirmationPending)
                assertFalse(draft.needsHistoricalSendRead())
                assertTrue(diagnostics.any { it.eventType == "MESSAGE_SEND_REHYDRATED" &&
                    it.traceId == requestId && it.taskId == owner.originTaskId })
                assertNotSent()
                // Reconstruction evidence cannot be reused as the next composer baseline.
                handleGreetingTestBatch(runtime, batch(), original)
                handleGreetingTestBatch(runtime, batch(11L).copy(ocrRetryableFailure = true), original)
                assertNotSent()
                composer = "user-edited"
                handleGreetingTestBatch(runtime, batch(12L), original)
                assertNotSent()
                composer = ""
                handleGreetingTestBatch(runtime, batch(13L), original)
                runUntil(scheduler, 30) { sent.size == 1 && draft.isSendConfirmationPending }
                assertEquals(listOf(secondText), sent)
                assertEquals(first, segments[first.taskId])
                assertEquals(ReplySegmentTaskStatus.SENT_UNCONFIRMED, segments[second.taskId]?.status)
                assertEquals(ReplyTaskStatus.SENT_UNCONFIRMED, owner.status)
                handleGreetingTestBatch(runtime, batch(14L), original)
                assertEquals(ReplyTaskStatus.SENT_UNCONFIRMED, owner.status)
                handleGreetingTestBatch(runtime, batch(15L, includeSecond = true), original)
                assertEquals(ReplyTaskStatus.SENT, owner.status)
                assertEquals(first, segments[first.taskId])
                assertEquals(ReplySegmentTaskStatus.SENT, segments[second.taskId]?.status)
                assertEquals(listOf(secondText), sent)
                assertEquals(secondText, writes.last())
                assertFalse(draft.isSendConfirmationPending)
                assertFalse(draft.isConversationReturnBlocked)
                assertTrue(diagnostics.any { it.eventType == "MESSAGE_SEND_COMPLETED" &&
                    it.traceId == requestId && it.taskId == owner.originTaskId })
            }

            fun receipt() = requireNotNull(segments[second.taskId]?.confirmationId)
        }

        fun verifyGreetingEntryRouteRetryWakesAfterReady() {
            val scheduler = SharedRuntimeTestScheduler()
            val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
            val manager = UnifiedRecoveryTransactionManager({ 0L })
            val logs = ArrayList<String>()
            val candidate = sessionCandidate(completeBoundaryEvidence = true)
            val port = FakeChatPort().apply {
                sessionRunEnabled = true
                receivedGreetingsWorkflowEnabled = true
                entryNavigationPending = true
                receivedGreetingsIdleStepAccepted = false
                receivedGreetingsTraversalStatusValue = ReceivedGreetingsTraversalStatus.NAVIGATING
                provideMessageTabPositionEvidence = true
                page = ChatPageSnapshot(
                    packageName = "com.immomo.momo",
                    activityClass = "com.immomo.momo.maintab.MaintabActivity",
                    pageKind = ChatPageKind.CHAT_LIST,
                    scannedNodeCount = 80,
                    editableInputCount = 0,
                    messageListCount = 0,
                    sendActionCount = 0,
                    messageRelatedViewIdCount = 0,
                    hasChatTab = true,
                    messageListTarget = null,
                    inputFieldTarget = null,
                    chatListViewport = ScreenRect(0, 120, 720, 1480),
                    chatListCandidates = listOf(candidate),
                    windowGeneration = 1L
                )
            }
            var held = true
            var independentRechecks = 0
            val runtime = AiReplyObservationRuntime(
                scheduler = scheduler, sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
                chatPagePort = port, chatMessagePort = port, chatSessionManagementPort = port,
                receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(
                    port, null,
                    onVerifiedGreetingEntryRouteRecheck = {
                        if (held) { independentRechecks++; true } else false
                    }
                ),
                gesturePolicy = NoOpGestureApi, taskCoordinator = tasks, recoveryTransactionManager = manager,
                targetPackage = { "com.immomo.momo" }, isAiReplyActive = { true }, onLog = logs::add,
                inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
                fullInspectionDebounceMs = 300L, regionRefreshDebounceMs = 500L,
            )
            activateGreetingTestFlow(runtime)
            val lease = requireNotNull(tasks.currentLease())
            val taskId = ReceivedGreetingsTaskController.TASK_ID
            observeRecovery(runtime)
            for (delay in listOf(500L, 1_000L, 2_000L)) {
                assertTrue("missing entry-route retry $delay", scheduler.hasPendingDelay(delay))
                scheduler.runNextWithDelay(delay)
            }
            assertEquals(4, independentRechecks)
            assertTrue(scheduler.hasPendingDelay(5_000L))
            assertEquals(lease, tasks.currentLease())
            assertNull(manager.snapshot(taskId))
            val retired = scheduler.pendingCallback(5_000L)
            val readsBefore = port.fullInspections
            val stepsBefore = port.receivedGreetingsIdleSteps
            // A passive event or another task's READY cannot consume the hold.
            assertTrue(runtime.requestPageRouteObservation())
            assertTrue(runtime.requestPageRouteObservation(recoveredTaskId = PrivateMessagesTaskController.TASK_ID))
            assertTrue(scheduler.hasPendingDelay(5_000L))
            held = false
            port.receivedGreetingsIdleStepAccepted = true
            assertTrue(runtime.requestPageRouteObservation(recoveredTaskId = taskId))
            assertFalse(scheduler.hasPendingDelay(5_000L))
            assertTrue(scheduler.hasPendingDelay(0L))
            // Deliver an already dequeued stale callback; it must not read or advance.
            retired()
            assertEquals(readsBefore, port.fullInspections)
            assertEquals(stepsBefore, port.receivedGreetingsIdleSteps)
            scheduler.runNextWithDelay(0L)
            assertTrue(port.fullInspections > readsBefore)
            assertTrue(port.receivedGreetingsIdleSteps > stepsBefore)
            assertEquals(lease, tasks.currentLease())
            assertEquals(0, port.messageReads)
            assertEquals(0, port.greetingSendJournalWrites)
            assertTrue(logs.any { it.contains("ROUTE_READY_WAKE") })
            // A new hold starts at the first backoff interval, not the retired 5s.
            held = true
            port.receivedGreetingsIdleStepAccepted = false
            observeRecovery(runtime)
            assertTrue(scheduler.hasPendingDelay(500L))
        }

        fun verifyColdCheckpointRecoveryRestartsPendingStartupProof(
            fault: String? = null, confirmedReturnPending: Boolean = false,
            failTapMemorySave: Boolean = false, historicalUnreadFault: String? = null,
            resumeInterruptedRun: Boolean = false
        ) {
            val scheduler = SharedRuntimeTestScheduler()
            val startupFaults = mutableListOf<com.freedom.core.logging.RunDiagnosticInput>()
            val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
            val logs = ArrayList<String>()
            val manager = UnifiedRecoveryTransactionManager({ 0L }, onLog = logs::add)
            // The recovery scheduler arms its next long timer before requesting the
            // current 0ms observation. FIFO registration order can starve that observation
            // by repeatedly replacing it; Android executes the due observation first.
            fun awaitStage(stage: String, condition: () -> Boolean) {
                var steps = 0
                while (!condition() && steps < 80 && scheduler.pendingCount() > 0) {
                    scheduler.runNextShortestDelay()
                    steps++
                }
                assertTrue("E1 $stage not reached after $steps scheduler steps; " +
                    "nextDelay=${scheduler.shortestPendingDelay()}; recentLogs=${logs.takeLast(24).joinToString("\\n")}", condition())
            }
            val completed = sessionCandidate(rowIndex = 1, nameText = "Previously processed",
                unreadStatus = ChatUnreadStatus.READ, completeBoundaryEvidence = true)
            val next = sessionCandidate(rowIndex = 0, nameText = "Pending contact",
                completeBoundaryEvidence = true)
            val lowerRead = sessionCandidate(rowIndex = 2, nameText = "Lower read contact",
                unreadStatus = ChatUnreadStatus.READ, completeBoundaryEvidence = true)
            val inbox = chatDetailSnapshot().copy(
                activityClass = "com.immomo.momo.maintab.MaintabActivity",
                pageKind = ChatPageKind.CHAT_LIST, scannedNodeCount = 80,
                editableInputCount = 0, messageListCount = 0, sendActionCount = 0,
                messageRelatedViewIdCount = 0, hasChatTab = true, chatTitleText = null,
                messageListTarget = null, inputFieldTarget = null,
                chatListViewport = ScreenRect(0, 120, 720, 1480),
                chatListCandidates = listOf(next, completed), windowGeneration = 1L
            )
            val readBoundary = inbox.copy(chatListCandidates = listOf(completed, lowerRead))
            val completedKey = ChatSessionManagementPolicy.stableSessionKey(completed)
            val nextKey = ChatSessionManagementPolicy.stableSessionKey(next)
            val originalVisit = UnfinishedPrivateSession(completedKey,
                ChatSessionManagementPolicy.stableSessionKeyForTitle(completed.nameText),
                ChatSessionManagementPolicy.stableSessionKeyForVerifiedContact("previously-verified"),
                "prior-conversation", 1L, replyRequestKey = "b".repeat(64))
            val contactRepository = InMemoryContactMessageLedgerRepository()
            if (confirmedReturnPending) {
                assertEquals(ContactSendRecordStatus.RECORDED, ContactMessageLedger(contactRepository)
                    .recordSuccessfulSend(originalVisit.verifiedKey, "prior-confirmed-receipt").status)
            }
            val saved = PrivateMessagesTraversalTaskExecutor().apply {
                phase = SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP
                initialInboxPositionCheckCompleted = true
                initialUnreadGateSwipeCompleted = true
                lockedUnreadSetFinalized = true
                normalInboxHadUnread = true
                lockedUnreadSessionKeys += setOf(completedKey, nextKey)
                if (!confirmedReturnPending) attemptedSessionKeys += completedKey
                prepareConfirmedSendReturnCheckpoint(runGeneration = checkpointRunGeneration, sendConfirmationId = "prior-confirmed-receipt", observedVisit = true, currentSessionKey = null)
                recordVerifiedViewport(inbox)
            }.checkpoint().let {
                if (confirmedReturnPending) it.copy(unfinishedSessions = listOf(originalVisit)) else it
            }.let {
                when (historicalUnreadFault) {
                    "LEGACY_UNKNOWN" -> it.copy(normalInboxUnreadStateUnknown = true,
                        lastStableVisibleKeys = listOf("retired-viewport"), lockedUnreadSetFinalized = false)
                    "NAMED_UNKNOWN" -> it.copy(normalInboxUnreadStateUnknown = true,
                        unresolvedUnknownUnreadKeys = setOf("retired-named-row"), lockedUnreadSetFinalized = false)
                    else -> it
                }
            }
            var persisted: PrivateMessagesTraversalCheckpoint? = saved
            var failReturnSave = confirmedReturnPending
            var failedReturnSaves = 0
            var rejectTapMemorySave = failTapMemorySave
            var failedTapSaves = 0
            val repository = object : PrivateMessagesTraversalCheckpointRepository {
                override fun load(nowEpochMs: Long) = persisted
                override fun save(checkpoint: PrivateMessagesTraversalCheckpoint) {
                    if (failReturnSave && originalVisit !in checkpoint.unfinishedSessions) {
                        failedReturnSaves++
                        error("injected return checkpoint write failure")
                    }
                    if (rejectTapMemorySave && checkpoint.unfinishedSessions.any {
                            it.sourceKey == nextKey && it.awaitingDetailVerification
                        }) {
                        failedTapSaves++
                        error("injected pre-tap checkpoint write failure")
                    }
                    persisted = checkpoint
                }
                override fun clear() { persisted = null }
            }
            val port = FakeChatPort().apply {
                sessionRunEnabled = true
                verifiedMessageWorkAreaNavigationSupported = true
                provideMessageTabPositionEvidence = true
                resolvedTapBounds = next.rowBounds
                deferSessionListSample = true
                page = inbox
            }
            val commands = mutableListOf<GestureIntentRequest>()
            val runtime = AiReplyObservationRuntime(
                scheduler = scheduler, sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
                chatPagePort = port, chatMessagePort = port, chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
                gesturePolicy = object : TestGestureApi {
                    override fun execute(command: GestureIntentRequest, listener: GestureExecutionListener): GestureSubmission {
                        // A genuine admission through the production row executor, not a
                        // simulated successful business visit or receipt.
                        assertEquals(PrivateMessagesTaskController.TASK_ID, tasks.currentLease()?.taskId)
                        if (command.kind == GestureKind.TAP) {
                            val durableIntent = requireNotNull(persisted).unfinishedSessions.single { it.sourceKey == nextKey }
                            assertTrue("Tap must never reach the gesture API before durable memory", durableIntent.awaitingDetailVerification)
                            assertNull(durableIntent.replyRequestKey)
                        }
                        commands += command
                        val swipe = command.intent as? GestureIntent.VerticalSwipe
                        if (swipe != null) {
                            port.page = if (swipe.direction == VerticalSwipeDirection.UP) readBoundary else inbox
                            listener.onResult(GestureExecutionResult(command.id, GestureExecutionStatus.COMPLETED))
                        }
                        return GestureSubmission.ACCEPTED
                    }
                },
                taskCoordinator = tasks, recoveryTransactionManager = manager,
                privateMessagesCheckpointRepository = repository,
                contactMessageLedgerRepository = contactRepository,
                privateSettledVisitReceiptMatches = { visit, receipt ->
                    confirmedReturnPending && visit == originalVisit && receipt == "prior-confirmed-receipt"
                },
                onStartupPageFault = startupFaults::add,
                targetPackage = { "com.immomo.momo" }, isAiReplyActive = { true }, onLog = logs::add,
                inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
                fullInspectionDebounceMs = 300L, regionRefreshDebounceMs = 500L
            )
            assertTrue(runtime.preparePageSelectedStartup(PrivateMessagesTaskController.TASK_ID, resumeInterruptedRun))
            assertTrue(logs.any { it.contains("统一恢复[CHECKPOINT_LOADED]") })
            assertTrue(commands.isEmpty())
            assertEquals(0, port.sessionListSamples)
            if (resumeInterruptedRun) {
                awaitStage("live recovery blocked") { logs.any { it.contains("ORIGINAL_UNKNOWN_STILL_BLOCKED") } }
                assertTrue(logs.any { it.contains("PRIVATE_HISTORY SERVICE_RECONNECT") })
                assertFalse(logs.any { it.contains("统一页面恢复[RECOVERY_VERIFIED]") })
                assertTrue(commands.isEmpty())
                assertEquals(0, port.sessionListSamples)
                assertEquals(saved, persisted)
                return
            }
            awaitStage("checkpoint recovery") { logs.any { it.contains("统一页面恢复[RECOVERY_VERIFIED]") } }
            assertTrue(logs.any { it.contains("NEW_RUN_MEMORY_LOADED") })
            assertFalse(logs.any { it.contains("ORIGINAL_UNKNOWN_STILL_BLOCKED") })
            assertEquals(PrivateMessagesTaskController.TASK_ID, tasks.currentLease()?.taskId)
            assertTrue(logs.any { it.contains("CHECKPOINT_RECOVERY_HANDOFF") })
            assertTrue(commands.isEmpty())
            assertEquals("No list action before the independent startup proof", 0, port.sessionListSamples)
            assertEquals(0, port.messageWorkAreaEntryAttempts)
            assertFalse(logs.any { it.contains("AI 启动导航[CONFIRMED]") })

            // An ordinary observation while the three-snapshot proof is pending cannot
            // duplicate the startup verifier or grant permission to open a conversation.
            observeRecovery(runtime)
            assertTrue(commands.isEmpty())
            assertEquals(0, port.sessionListSamples)
            if (fault == "LOST_CONTINUATION") {
                // Simulate a lost/cancelled startup timer without setting production
                // proof or lease flags. One real fresh observation must rearm it.
                val stale = scheduler.pendingCallback(300L)
                val coordinator = AiReplyObservationRuntime::class.java
                    .getDeclaredMethod("getStartupReadinessCoordinator").apply { isAccessible = true }
                    .invoke(runtime) as AiReplyStartupReadinessCoordinator
                coordinator.cancelRecovery()
                observeRecovery(runtime)
                assertEquals("UNKNOWN_STARTUP_CONTINUATION_LOST", startupFaults.single().reason)
                assertTrue(scheduler.hasPendingDelay(400L))
                stale() // old cancelled callback must not retire the replacement timer
                assertTrue(scheduler.hasPendingDelay(400L))
                observeRecovery(runtime)
                assertEquals(1, startupFaults.size)
                assertTrue(commands.isEmpty())
                assertEquals(0, port.sessionListSamples)
            } else if (fault == "UNSTABLE_PROOF") {
                // Every sample is individually legal but no three are stable.
                // Exhaust the existing budget without an external page event.
                repeat(76) { index ->
                    port.page = inbox.copy(chatListViewport =
                        ScreenRect(0, 120, 720, if (index % 2 == 0) 1470 else 1480))
                    scheduler.runNextWithDelay(300L)
                    assertTrue(commands.isEmpty())
                    assertEquals(0, port.sessionListSamples)
                }
                assertEquals("UNKNOWN_STARTUP_PROOF_EXHAUSTED", startupFaults.single().reason)
                assertTrue(logs.any { it.contains("READINESS_TIMEOUT") })
                port.page = inbox
            }
            if (fault != null) {
                val evidence = startupFaults.single()
                assertEquals(PrivateMessagesTaskController.TASK_ID, evidence.taskId)
                assertEquals(0L, evidence.requestGeneration)
                assertEquals(1, evidence.windowId)
                assertEquals(1L, evidence.pageGeneration)
                assertEquals("UNKNOWN", evidence.result)
            }
            if (confirmedReturnPending) {
                awaitStage("return checkpoint write failure") { failedReturnSaves > 0 }
                assertEquals(listOf(originalVisit), persisted?.unfinishedSessions)
                assertTrue(commands.isEmpty())
                assertEquals(0, port.navigateBackCalls)
                assertFalse(logs.any { it.contains("PAIRED_QUOTA[COUNT]") })
                failReturnSave = false
            }
            awaitStage("fresh read boundary and list sample") { port.pendingSessionListSample != null }
            assertTrue(logs.any { it.contains("启动准入[UNREAD_BOUNDARY_CONFIRMED]") })
            assertEquals(VerticalSwipeDirection.UP, (commands.single().intent as GestureIntent.VerticalSwipe).direction)
            assertTrue(commands.none { it.kind == GestureKind.TAP })
            if (confirmedReturnPending) {
                assertTrue(persisted?.unfinishedSessions?.isEmpty() == true)
                assertTrue(logs.any { it.contains("PRIVATE_COMPLETION RETURN_VERIFIED") })
                assertEquals(1, ContactMessageLedger(contactRepository).successfulSendCount(originalVisit.verifiedKey))
                assertFalse(logs.any { it.contains("PAIRED_QUOTA[COUNT]") })
            }
            assertTrue(logs.any { it.contains("AI 启动导航[STABILITY_SAMPLE]") })
            assertTrue(logs.any { it.contains("AI 启动导航[CONFIRMED]") })
            assertEquals(if (fault == "UNSTABLE_PROOF") 2 else 1,
                logs.count { it.contains("CHECKPOINT_RECOVERY_HANDOFF") })
            assertEquals(if (fault == null) 0 else 1, startupFaults.size)
            assertEquals(0, port.messageWorkAreaEntryAttempts)
            assertTrue(commands.none { it.kind == GestureKind.TAP })
            assertEquals(1, port.sessionListSamples)
            assertEquals("prior-confirmed-receipt", persisted?.lastSuccessfulTaskId)
            assertEquals(confirmedReturnPending, persisted?.attemptedSessionKeys?.contains(completedKey) == true)
            assertFalse(persisted?.attemptedSessionKeys?.contains(nextKey) == true)
            assertEquals(SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP.name, persisted?.phase)

            // Exercise the existing asynchronous sample continuation; no manual page
            // event or direct list handler is needed after the callback.
            requireNotNull(port.pendingSessionListSample).invoke(null)
            port.pendingSessionListSample = null
            awaitStage("ordinary return scan sample") { port.pendingSessionListSample != null }
            assertEquals(2, commands.size)
            assertEquals(VerticalSwipeDirection.DOWN, (commands.last().intent as GestureIntent.VerticalSwipe).direction)
            assertTrue(commands.none { it.kind == GestureKind.TAP })
            requireNotNull(port.pendingSessionListSample).invoke(null)
            port.pendingSessionListSample = null
            if (failTapMemorySave) {
                awaitStage("pre-tap memory write failed") { failedTapSaves > 0 }
                assertTrue(commands.none { it.kind == GestureKind.TAP })
                assertTrue(requireNotNull(persisted).unfinishedSessions.none { it.sourceKey == nextKey })
                rejectTapMemorySave = false
            }
            awaitStage("fresh unread row tap") { commands.any { it.kind == GestureKind.TAP } }
            assertEquals(3, commands.size)
            assertEquals(GestureKind.TAP, commands.last().kind)
            assertEquals(if (failTapMemorySave) listOf(next.nameText, next.nameText) else listOf(next.nameText),
                port.resolvedTapCandidateNames)
            assertEquals("prior-confirmed-receipt", persisted?.lastSuccessfulTaskId)
            assertEquals(confirmedReturnPending, persisted?.attemptedSessionKeys?.contains(completedKey) == true)
            assertEquals(0, port.messageReads)
            assertEquals(0, port.navigateBackCalls)
            val tapMemory = requireNotNull(persisted).unfinishedSessions.single { it.sourceKey == nextKey }
            assertTrue(tapMemory.awaitingDetailVerification)
            assertFalse(requireNotNull(persisted).attemptedSessionKeys.contains(nextKey))
            if (historicalUnreadFault == "NAMED_UNKNOWN") {
                assertTrue("Named historical debt is not silently completed",
                    "identity:retired-named-row" in requireNotNull(persisted).unresolvedIncompleteUnreadKeys)
            }
        }

        fun verifyUnverifiedGreetingDetailIsolationDoesNotReadOrReplaceVisit() {
            val scheduler = SharedRuntimeTestScheduler()
            val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
            val manager = UnifiedRecoveryTransactionManager({ 0L })
            val logs = ArrayList<String>()
            val port = greetingDraftTestPort().apply {
                receivedGreetingsTraversalStatusValue = ReceivedGreetingsTraversalStatus.NAVIGATING
                unverifiedGreetingDetailReturnReady = true
                page = chatDetailSnapshot(windowGeneration = 6L).copy(windowGeneration = 6L)
            }
            val coordinator = PageObservationCoordinator(scheduler)
            val runtime = AiReplyObservationRuntime(
                scheduler = scheduler, sharedPageObservationCoordinator = coordinator,
                chatPagePort = port, chatMessagePort = port, chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
                gesturePolicy = NoOpGestureApi, taskCoordinator = tasks, recoveryTransactionManager = manager,
                targetPackage = { "com.immomo.momo" }, isAiReplyActive = { true }, onLog = logs::add,
                inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
                fullInspectionDebounceMs = 300L, regionRefreshDebounceMs = 500L
            )
            val flow = activateGreetingTestFlow(runtime)
            val lease = requireNotNull(tasks.currentLease())
            val featureCoordinator = AiReplyObservationRuntime::class.java
                .getDeclaredField("pageObservationCoordinator\$delegate").apply { isAccessible = true }
                .get(runtime).let { (it as Lazy<*>).value as MomoPageObservationCoordinator }
            featureCoordinator.lastPageInspection = port.page.copy(
                activityClass = "NewSayHiSessionListActivity", pageKind = ChatPageKind.NON_CHAT,
                chatTitleText = null, messageListTarget = null, inputFieldTarget = null,
                windowGeneration = 5L, editableInputCount = 0, messageListCount = 0,
                sendActionCount = 0, messageRelatedViewIdCount = 0
            )
            observeRecovery(runtime)
            runUntil(scheduler, 8) { logs.any { it.contains("UNVERIFIED_DETAIL_ISOLATION") } }
            assertTrue(logs.any { it.contains("UNVERIFIED_DETAIL_ISOLATION") })
            assertTrue(port.receivedGreetingsIdleSteps > 0)
            assertTrue(flow.isActive)
            assertEquals(lease, tasks.currentLease())
            assertNull(manager.snapshot(ReceivedGreetingsTaskController.TASK_ID))
            assertNull(flow.greetingChatBinding)
            assertEquals(0, port.messageReads)
            assertEquals(0, port.greetingSendJournalWrites)
            assertEquals(0, port.greetingDetailSuccessfulCompletions)
        }

        fun verifyNormalPairResumeDoesNotCreateUnknownRecovery(inbox: ChatPageSnapshot) {
            val scheduler = SharedRuntimeTestScheduler()
            val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
            val logs = ArrayList<String>()
            val window = inbox.chatListCandidates.first().rowTarget.window
            val fresh = inbox.copy(
                screenBounds = ScreenRect(0, 0, 720, 1600),
                sessionListNavigationTarget = SessionListNavigationTarget(
                    NodeTarget(window, NodePath(listOf(0, 2, 1))),
                    ScreenRect(288, 1486, 432, 1600)
                )
            )
            val port = FakeChatPort().apply { sessionRunEnabled = true; page = fresh }
            val runtime = AiReplyObservationRuntime(
                scheduler = scheduler, sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
                chatPagePort = port, chatMessagePort = port, chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
                gesturePolicy = NoOpGestureApi, taskCoordinator = tasks,
                targetPackage = { "com.immomo.momo" }, isAiReplyActive = { true }, onLog = logs::add,
                inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
                fullInspectionDebounceMs = 300L, regionRefreshDebounceMs = 500L
            )
            startPrivateRunFixture(runtime)
            assertEquals(PrivateMessagesTaskController.TASK_ID, tasks.currentLease()?.taskId)
            AiReplyObservationRuntime::class.java.getDeclaredField("sessionRunStarted").apply {
                isAccessible = true
            }.setBoolean(runtime, true)
            val owner = AiReplyObservationRuntime::class.java.getDeclaredField("taskOwnership").apply {
                isAccessible = true
            }.get(runtime) as AiReplyTaskOwnership
            val executor = AiReplyObservationRuntime::class.java.getDeclaredField("privateMessagesTraversalTaskExecutor").apply {
                isAccessible = true
            }.get(runtime) as PrivateMessagesTraversalTaskExecutor
            executor.recordVerifiedViewport(fresh)
            executor.prepareConfirmedSendReturnCheckpoint(runGeneration = executor.checkpointRunGeneration, sendConfirmationId = "confirmed-send", observedVisit = true, currentSessionKey = null)
            val before = executor.attemptedSessionKeys.toSet()
            val schedule = AiReplyObservationRuntime::class.java.getDeclaredMethod(
                "schedulePairedContinuation", AiReplyTaskYieldReason::class.java,
                AiReplyTaskYieldReason::class.java, Boolean::class.javaPrimitiveType!!
            ).apply { isAccessible = true }
            schedule.invoke(runtime, AiReplyTaskYieldReason.SAFE_SESSION_BOUNDARY,
                AiReplyTaskYieldReason.SAFE_SESSION_BOUNDARY, true)
            assertEquals(AiReplyTaskOwnership.PairWakeMode.RESUME_PRIVATE, owner.pairWake?.mode)
            assertFalse(runtime.isObservedPrivateRecoveryPending())
            val observe = AiReplyObservationRuntime::class.java.getDeclaredMethod(
                "observePairWake", ObservationResult::class.java, ChatPageSnapshot::class.java, String::class.java
            ).apply { isAccessible = true }
            val confirmed = ObservationResult(ObservationStatus.CONFIRMED_PAGE, "test", fresh)
            observe.invoke(runtime, confirmed, fresh, "AI_REPLY_PRIVATE_MESSAGES")
            assertNotNull("one sample cannot admit continuation", owner.pairWake)
            observe.invoke(runtime, confirmed, fresh, "AI_REPLY_PRIVATE_MESSAGES")
            assertNull(owner.pairWake)
            assertFalse(runtime.isObservedPrivateRecoveryPending())
            assertEquals(before, executor.attemptedSessionKeys.toSet())
            assertEquals("confirmed-send", executor.checkpointLastSuccessfulTaskId)
            assertEquals(0, port.messageReads)
            assertEquals(0, port.navigateBackCalls)
            assertTrue(logs.any { it.contains("跨任务循环[CURSOR_RESUME]") })
            assertFalse(logs.any { it.contains("PRIVATE_RESUME_AFTER_GREETINGS") || it.contains("PRIVATE_RESUME_AFTER_PAIR_IDLE") })
        }

        fun verifyDraftChunkAndDurableSegmentRecovery(taskId: String) {
            val answer = "你好呀今天好吗"
            val secondAnswer = "明天再聊呀"
            for (scenario in listOf("VERIFY_HIDDEN", "WRITE_APPLIED_UNKNOWN", "USER_EDIT", "RESET", "SEND_UNKNOWN", "SEND_ASYNC_DEFERRED", "SEND_ASYNC_UNKNOWN", "SEND_ASYNC_STOPPED",
                    "MODEL_READY_LOST", "RUNTIME_READY_LOST", "FINAL_VERIFY_READY_LOST", "SEND_CONTROL_READY_LOST", "SEND_BASELINE_REPLAY",
                    "NEXT_SEGMENT_OCR_RECOVERY", "NEXT_SEGMENT_READY_LOST", "NEXT_SEGMENT_USER_STOPPED",
                    "SEGMENT_QUEUE_WRITE_FAILURE", "NEXT_SEGMENT_HISTORY_REBUILD", "GROUP_SETTLEMENT_RESTART")) {
                val greetingSource = if (taskId == ReceivedGreetingsTaskController.TASK_ID)
                    GreetingReplySource("greeting-row-hash", "greeting-platform-contact") else null
                val multiSegment = scenario in setOf("NEXT_SEGMENT_OCR_RECOVERY", "NEXT_SEGMENT_READY_LOST",
                    "NEXT_SEGMENT_USER_STOPPED", "SEGMENT_QUEUE_WRITE_FAILURE", "NEXT_SEGMENT_HISTORY_REBUILD",
                    "GROUP_SETTLEMENT_RESTART")
                val modelDraft = if (multiSegment) "$answer\\n$secondAnswer" else answer
                val scheduler = SharedRuntimeTestScheduler()
                val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
                val lease = requireNotNull(tasks.tryAcquire(taskId, 1L))
                val window = WindowRef("pkg", "activity", 7L, 21)
                val snapshot = ChatPageSnapshot("pkg", "activity", ChatPageKind.CHAT_DETAIL_CANDIDATE,
                    10, 1, 1, 1, 1, false, NodeTarget(window, NodePath(listOf(1))),
                    NodeTarget(window, NodePath(listOf(2))), chatTitleText = "与测试对话", windowGeneration = 7)
                val batch = ChatMessageBatch(MessageReadStatus.SUCCESS,
                    "pkg|21|7|conversation=${snapshot.conversationIdentityKey()}",
                    listOf(ChatMessage("id", ChatMessageDirection.INCOMING, ChatMessageType.TEXT, "你好",
                        ScreenRect(0, 10, 100, 30), DirectionEvidence.LAYOUT_ID_AND_HIERARCHY,
                        MessageContentQuality.VERIFIED)), 1, 1, false, 1L,
                    completeTailRowBounds = ScreenRect(0, 10, 100, 30))
                var ready = true
                var runtimeReady = true
                var interruptedModel: com.freedom.features.aireply.shared.reply.AiReplyPreSendModelFailure? = null
                var composer = ""
                var modelCalls = 0
                var sendCalls = 0
                var firstGestureResult: ((GestureExecutionResult) -> Unit)? = null
                var secondGestureResult: ((GestureExecutionResult) -> Unit)? = null
                var splitDraws = 0
                var fullDraftReads = 0
                var finalReadyLossInjected = false
                val dwellDraws = mutableListOf<Long>()
                val chooseLength: (Int, Int) -> Int = { min, _ -> min }
                val expectedChunks = DraftSegments.split(answer, chooseLength)
                val expectedSplitDraws = run {
                    var count = 0
                    DraftSegments.split(answer) { min, _ -> count++; min }
                    count
                }
                var privateBaselineCaptures = 0
                var greetingBaselineCaptures = 0
                val historicalOutgoing = batch.messages.single().copy(
                    id = "historical-outgoing", direction = ChatMessageDirection.OUTGOING, content = answer)
                val preSendKeys = if (scenario in setOf("SEND_UNKNOWN", "SEND_BASELINE_REPLAY"))
                    outgoingSendEvidenceKeys(batch.copy(messages = listOf(historicalOutgoing)))
                else emptySet()
                val writes = mutableListOf<String>()
                val sendDiagnostics = mutableListOf<RunDiagnosticInput>()
                val segments = linkedMapOf<String, ReplySegmentTaskRecord>()
                val journal = object : ReplySegmentTaskRepository {
                    override fun find(taskId: String) = segments[taskId]
                    override fun findByRequest(requestId: String) = segments.values.filter { it.requestId == requestId }
                    override fun findByConversation(conversationKey: String) = segments.values.filter { it.conversationKey == conversationKey }
                    override fun save(record: ReplySegmentTaskRecord) {
                        if (scenario == "SEGMENT_QUEUE_WRITE_FAILURE" && record.segmentIndex == 1)
                            error("injected second-segment write failure")
                        segments[record.taskId] = record
                    }
                    override fun update(record: ReplySegmentTaskRecord): Boolean {
                        val old = segments[record.taskId] ?: return false
                        if (!ReplySegmentTaskTransitions.isAllowed(old.status, record.status)) return false
                        segments[record.taskId] = record
                        return true
                    }
                }
                val requests = linkedMapOf<String, ReplyTaskRecord>()
                var groupWriteBlocked = scenario == "GROUP_SETTLEMENT_RESTART"
                var groupWrites = 0
                val requestJournal = object : ReplyTaskRepository {
                    override fun find(requestKey: String) = requests[requestKey]
                    override fun save(record: ReplyTaskRecord) { requests[record.requestKey] = record }
                    override fun tryClaim(record: ReplyTaskRecord, requestTimeoutMillis: Long): Boolean =
                        if (requests.containsKey(record.requestKey)) false else { save(record); true }
                    override fun updateStatus(requestKey: String, requestId: String, status: ReplyTaskStatus,
                                              updatedAtMillis: Long): Boolean {
                        val previous = requests[requestKey] ?: return false
                        if (previous.requestId != requestId || !ReplyTaskStatusTransitions.isAllowed(previous.status, status))
                            return false
                        if (status == ReplyTaskStatus.SENT && groupWriteBlocked) return false
                        if (status == ReplyTaskStatus.SENT) groupWrites++
                        save(previous.copy(status = status, updatedAtMillis = updatedAtMillis))
                        return true
                    }
                }
                val coordinator = AiReplyDraftCoordinator(
                    configurationRepository = object : AiModelConfigurationRepository {
                        override fun load() = AiModelConfiguration(apiBaseUrl = "https://example.com/v1",
                            modelName = "test", apiKey = "test", provider = AiModelServiceProvider.DEEPSEEK)
                        override fun save(configuration: AiModelConfiguration) = Unit
                        override fun clearApiKey() = Unit
                    },
                    cloudConsent = AiModelCloudConsent { true },
                    personalizationRepository = object : AiReplyPersonalizationRepository {
                        override fun load() = AiReplyPersonalization()
                        override fun save(personalization: AiReplyPersonalization) = Unit
                    },
                    inputPort = object : ChatDraftInputPort {
                        override fun writeDraft(target: ChatDraftInputTarget, expectedText: String, text: String): ChatDraftInputResult {
                            assertEquals(lease, target.taskLease)
                            if (!ready) return ChatDraftInputResult(ChatDraftInputStatus.STALE_CHAT)
                            if (composer != expectedText) return ChatDraftInputResult(ChatDraftInputStatus.INPUT_NOT_EMPTY)
                            composer = text
                            writes += text
                            return if (scenario == "WRITE_APPLIED_UNKNOWN" && writes.size == 1)
                                ChatDraftInputResult(ChatDraftInputStatus.ACTION_REJECTED, "INPUT_SET_TEXT_REJECTED")
                            else ChatDraftInputResult(ChatDraftInputStatus.WRITTEN)
                        }
                        override fun verifyDraft(target: ChatDraftInputTarget, text: String): ChatDraftInputResult {
                            val verified = ready && composer == text
                            if (verified && text == answer) {
                                fullDraftReads++
                                if (scenario == "FINAL_VERIFY_READY_LOST" && fullDraftReads == 2 && !finalReadyLossInjected) {
                                    finalReadyLossInjected = true
                                    runtimeReady = false
                                }
                            }
                            return ChatDraftInputResult(if (!ready) ChatDraftInputStatus.STALE_CHAT
                                else if (verified) ChatDraftInputStatus.VERIFIED else ChatDraftInputStatus.TEXT_MISMATCH)
                        }
                    },
                    scheduler = scheduler, isAiReplyActive = { runtimeReady }, onLog = {},
                    createGateway = { EngineBackedAiDecisionGateway(object : AiModelProvider {
                        override fun generate(request: AiModelRequest): AiModelResult {
                            modelCalls++
                            if (scenario == "MODEL_READY_LOST") runtimeReady = false
                            return AiModelResult("""{"action":"REPLY","reason":"OK","draft":"$modelDraft"}""",
                                "fake", "fake", TokenUsage(10, 20), "stop")
                        }
                    }, AiModelCloudConsent { true }) },
                    backgroundExecutor = Executor { it.run() }, nowMillis = { 1L }, chooseRandomInt = { min, max ->
                        if (min == 500 && max == 900) {
                            // Exercise both actual dwell endpoints without wall-clock sleep.
                            val selected = if (dwellDraws.size % 2 == 0) min else max
                            dwellDraws += selected.toLong()
                            selected
                        } else {
                            assertTrue(min == 0 && max in 1..2)
                            splitDraws++
                            chooseLength(min, max)
                        }
                    },
                    sendPort = object : ChatDraftSendPort {
                        override fun sendDraft(target: ChatDraftInputTarget, expectedText: String, @Suppress("UNUSED_PARAMETER") onGestureResult: (com.freedom.core.accessibility.gesture.GestureExecutionResult) -> Unit): ChatDraftInputResult {
                            if (scenario in setOf("SEND_ASYNC_DEFERRED", "SEND_ASYNC_UNKNOWN", "SEND_ASYNC_STOPPED")) {
                                assertEquals(lease, target.taskLease)
                                assertTrue(ready)
                                assertEquals(answer, expectedText)
                                assertEquals(answer, composer)
                                sendCalls++
                                if (sendCalls == 1) firstGestureResult = onGestureResult
                                else if (sendCalls == 2) secondGestureResult = onGestureResult
                                else error("unexpected extra send")
                                return ChatDraftInputResult(ChatDraftInputStatus.SEND_SUBMITTED,
                                    awaitsTerminalGestureResult = true)
                            }
                            assertEquals(lease, target.taskLease)
                            assertTrue(ready)
                            val expectedSegment = if (multiSegment && sendCalls >= 2) secondAnswer else answer
                            assertEquals(expectedSegment, expectedText)
                            assertEquals(expectedSegment, composer)
                            sendCalls++
                            if (scenario == "SEND_UNKNOWN") error("dispatch result lost")
                            return if (sendCalls == 1)
                                ChatDraftInputResult(ChatDraftInputStatus.SEND_GESTURE_REJECTED, "DEFERRED_NOT_READY")
                            else ChatDraftInputResult(ChatDraftInputStatus.SEND_SUBMITTED)
                        }
                    },
                    replyTaskRepository = if (scenario in setOf("NEXT_SEGMENT_HISTORY_REBUILD",
                        "GROUP_SETTLEMENT_RESTART", "SEND_ASYNC_DEFERRED", "SEND_ASYNC_UNKNOWN",
                        "SEND_ASYNC_STOPPED")) requestJournal else null,
                    replySegmentTaskRepository = journal, captureTaskLease = { lease },
                    onPreSendModelFailure = { interruptedModel = it },
                    onDiagnosticLog = { sendDiagnostics.add(it) },
                    capturePreSendOutgoingKeys = { origin, _ ->
                        if (origin == ReplyOriginPolicy.ORIGINAL_VISIT_LINK) { privateBaselineCaptures++; preSendKeys }
                        else { greetingBaselineCaptures++; preSendKeys }
                    }
                )
                fun confirmHistory(
                    current: ChatMessageBatch, page: ChatPageSnapshot,
                    openedAt: Long? = null, requestKey: String? = null
                ): ReplySendTransactionOutcome =
                    if (greetingSource == null) coordinator.confirmSendTransaction(current, page, openedAt, requestKey)
                    else coordinator.confirmSendTransaction(current, page, greetingSource =
                        (if (requestKey == "wrong-request") greetingSource.copy(rowKeyHash = "other-row") else greetingSource)
                            .toReplySourceEvidence())
                assertTrue(scenario, coordinator.generateVisibleDraft(batch, snapshot, taskId = taskId,
                    greetingSource = greetingSource?.toReplySourceEvidence()))
                if (scenario == "SEGMENT_QUEUE_WRITE_FAILURE") {
                    runUntil(scheduler, 30) { !coordinator.isPending }
                    assertEquals(1, modelCalls)
                    assertEquals(1, segments.size)
                    assertEquals(ReplySegmentTaskStatus.CREATED, segments.values.single().status)
                    assertTrue(writes.isEmpty())
                    assertEquals(0, sendCalls)
                    continue
                }
                if (scenario == "MODEL_READY_LOST") {
                    val failure = requireNotNull(interruptedModel)
                    assertEquals("MODEL_PAGE_REVALIDATION_REQUIRED", failure.reasonCode)
                    assertEquals(lease, failure.taskLease)
                    assertEquals(0, failure.attempts)
                    assertFalse(failure.readyToDefer)
                    assertFalse(coordinator.isPending)
                    assertTrue(segments.isEmpty())
                    assertEquals(1, modelCalls)
                    assertEquals(0, sendCalls)
                    assertTrue(writes.isEmpty())
                    continue
                }
                runUntil(scheduler, 30) { writes.size == 1 }
                assertEquals(expectedChunks.first(), writes.single())
                assertEquals(expectedSplitDraws, splitDraws)
                if (scenario != "WRITE_APPLIED_UNKNOWN") {
                    assertTrue(scheduler.hasPendingDelay(500L))
                    assertEquals(0, sendCalls)
                }
                if (scenario == "FINAL_VERIFY_READY_LOST") {
                    runUntil(scheduler, 30) { finalReadyLossInjected }
                    assertEquals(answer, composer)
                    assertEquals(0, sendCalls)
                    assertEquals(expectedSplitDraws, splitDraws)
                    assertTrue(coordinator.isPending)
                    runtimeReady = true
                }
                if (scenario == "RUNTIME_READY_LOST") {
                    runtimeReady = false
                    repeat(7) { scheduler.runNext() }
                    assertEquals(1, writes.size)
                    assertEquals(0, sendCalls)
                    assertTrue(coordinator.isPending)
                    runtimeReady = true
                }
                if (scenario in setOf("VERIFY_HIDDEN", "USER_EDIT", "RESET")) {
                    ready = false
                    repeat(7) { scheduler.runNext() }
                    assertEquals(1, writes.size)
                    assertEquals(0, sendCalls)
                    assertTrue(coordinator.isPending)
                    if (scenario == "RESET") {
                        coordinator.resetForRuntimeReset()
                        ready = true
                        repeat(scheduler.pendingCount()) { scheduler.runNext() }
                        assertEquals(1, writes.size)
                        assertEquals(0, sendCalls)
                        continue
                    }
                    if (scenario == "USER_EDIT") composer = "人工编辑"
                    ready = true
                    if (scenario == "USER_EDIT") {
                        runUntil(scheduler, 30) { !coordinator.isPending }
                        assertEquals("人工编辑", composer)
                        assertEquals(1, writes.size)
                        assertEquals(0, sendCalls)
                        continue
                    }
                }
                if (scenario in setOf("SEND_ASYNC_UNKNOWN", "SEND_ASYNC_STOPPED")) {
                    runUntil(scheduler, 30) { coordinator.isSendConfirmationPending }
                    assertEquals(1, sendCalls)
                    assertEquals(ReplySegmentTaskStatus.SENDING, segments.values.single().status)
                    val originalWrites = writes.toList()
                    if (scenario == "SEND_ASYNC_STOPPED") {
                        coordinator.resetForRuntimeReset()
                        requireNotNull(firstGestureResult)(GestureExecutionResult(
                            "first-send", GestureExecutionStatus.DEFERRED))
                        repeat(scheduler.pendingCount()) { scheduler.runNext() }
                        assertFalse(coordinator.isSendControlRecoveryPending)
                        assertFalse(coordinator.isSendConfirmationPending)
                        assertEquals(ReplySegmentTaskStatus.UNKNOWN, segments.values.single().status)
                    } else {
                        requireNotNull(firstGestureResult)(GestureExecutionResult(
                            "first-send", GestureExecutionStatus.CANCELLED))
                        runUntil(scheduler, 30) { segments.values.single().status == ReplySegmentTaskStatus.UNKNOWN }
                        assertEquals(ReplyTaskStatus.UNKNOWN, requests.values.single().status)
                        repeat(8) {
                            val held = confirmHistory(batch.copy(capturedAtMillis = 2L + it), snapshot)
                            assertNull(held.finalSendConfirmationId)
                        }
                        assertFalse(coordinator.isSendControlRecoveryPending)
                        assertTrue(coordinator.isSendConfirmationPending)
                    }
                    assertEquals(originalWrites, writes)
                    assertEquals(1, sendCalls)
                    assertEquals(1, modelCalls)
                    continue
                }
                if (scenario == "SEND_ASYNC_DEFERRED") {
                    runUntil(scheduler, 30) { coordinator.isSendConfirmationPending }
                    assertEquals(1, sendCalls)
                    assertEquals(ReplySegmentTaskStatus.SENDING, segments.values.single().status)
                    assertEquals(ReplyTaskStatus.SENDING, requests.values.single().status)
                    // Even repeated observations cannot turn queue acceptance into UNKNOWN or a receipt.
                    repeat(8) {
                        assertEquals(SendConfirmationResult.WAITING, confirmHistory(
                            batch.copy(capturedAtMillis = 2L + it), snapshot).status)
                    }
                    assertTrue(sendDiagnostics.none { it.eventType == "MESSAGE_SEND_UNCERTAIN" })
                    runtimeReady = false
                    requireNotNull(firstGestureResult)(GestureExecutionResult(
                        "first-send", GestureExecutionStatus.DEFERRED, "deferred_not_ready"))
                    runUntil(scheduler, 30) { coordinator.isSendControlRecoveryPending }
                    assertFalse(coordinator.isSendConfirmationPending)
                    assertEquals(ReplyTaskStatus.PENDING_SEND, requests.values.single().status)
                    assertTrue(sendDiagnostics.any { it.eventType == "MESSAGE_SEND_DEFERRED" &&
                        it.reason == "GESTURE_NOT_DISPATCHED" })
                    repeat(3) { scheduler.runNext() }
                    assertEquals(1, sendCalls)
                    runtimeReady = true
                    ready = false
                    repeat(3) { scheduler.runNext() }
                    assertEquals(1, sendCalls)
                    ready = true
                    composer = "人工编辑"
                    val originalWrites = writes.toList()
                    repeat(3) { scheduler.runNext() }
                    assertEquals(1, sendCalls)
                    assertEquals(originalWrites, writes)
                    assertEquals("人工编辑", composer)
                    composer = answer
                }
                if (scenario != "SEND_UNKNOWN") {
                    runUntil(scheduler, 30) { coordinator.isSendControlRecoveryPending }
                    assertEquals(1, sendCalls)
                    assertEquals(ReplySegmentTaskStatus.PENDING_SEND,
                        (if (multiSegment) segments.values.single { it.segmentIndex == 0 } else segments.values.single()).status)
                }
                if (scenario == "SEND_CONTROL_READY_LOST") {
                    runtimeReady = false
                    repeat(4) { scheduler.runNext() }
                    assertEquals(1, sendCalls)
                    assertTrue(coordinator.isSendControlRecoveryPending)
                    runtimeReady = true
                }
                runUntil(scheduler, 30) { coordinator.isSendConfirmationPending }
                if (scenario == "SEND_ASYNC_DEFERRED") {
                    assertEquals(2, sendCalls)
                    // Duplicate old callback cannot settle the new attempt.
                    requireNotNull(firstGestureResult)(GestureExecutionResult("first-send", GestureExecutionStatus.DEFERRED))
                    requireNotNull(secondGestureResult)(GestureExecutionResult("second-send", GestureExecutionStatus.COMPLETED))
                    runUntil(scheduler, 30) { segments.values.single().status == ReplySegmentTaskStatus.SENT_UNCONFIRMED }
                    assertEquals(ReplyTaskStatus.SENT_UNCONFIRMED, requests.values.single().status)
                }
                assertEquals(1, modelCalls)
                assertEquals(expectedChunks.size, writes.size)
                assertEquals(expectedChunks.indices.map { expectedChunks.take(it + 1).joinToString("") }, writes)
                assertEquals(expectedSplitDraws, splitDraws)
                assertTrue(dwellDraws.size >= writes.size)
                assertTrue(dwellDraws.all { it in 500L..900L })
                assertTrue(dwellDraws.containsAll(listOf(500L, 900L)))
                assertEquals(answer, composer)
                assertEquals(if (scenario == "SEND_UNKNOWN") 1 else 2, sendCalls)
                // The other business's baseline cannot be borrowed, including on a retry.
                assertEquals(if (taskId == PrivateMessagesTaskController.TASK_ID) sendCalls else 0,
                    privateBaselineCaptures)
                assertEquals(if (taskId == ReceivedGreetingsTaskController.TASK_ID) sendCalls else 0,
                    greetingBaselineCaptures)
                if (scenario in setOf("SEND_UNKNOWN", "SEND_BASELINE_REPLAY")) {
                    val held = confirmHistory(batch.copy(
                        messages = listOf(historicalOutgoing), capturedAtMillis = 2L), snapshot)
                    assertEquals(SendConfirmationResult.WAITING, held.status)
                    assertNull(held.finalSendConfirmationId)
                    assertTrue(coordinator.isSendConfirmationPending)
                    assertEquals(if (scenario == "SEND_UNKNOWN") 1 else 2, sendCalls)
                    assertTrue(segments.values.all { it.status != ReplySegmentTaskStatus.SENT })
                    assertEquals(1, modelCalls)
                }
                val outgoing = batch.messages.single().copy(id = "outgoing", direction = ChatMessageDirection.OUTGOING,
                    content = answer)
                val confirmed = batch.copy(messages = listOf(outgoing), capturedAtMillis = 2L)
                if (scenario == "SEND_UNKNOWN") {
                    assertEquals(ReplySegmentTaskStatus.UNKNOWN, segments.values.single().status)
                    assertNull(confirmHistory(confirmed, snapshot).finalSendConfirmationId)
                    assertTrue(coordinator.isSendConfirmationPending)
                }
                val result = confirmHistory(confirmed.copy(capturedAtMillis = 3L), snapshot)
                if (multiSegment) {
                    assertEquals(SendConfirmationResult.WAITING, result.status)
                    assertNull(result.finalSendConfirmationId)
                    val first = segments.values.single { it.segmentIndex == 0 }
                    val second = segments.values.single { it.segmentIndex == 1 }
                    assertEquals(ReplySegmentTaskStatus.SENT, first.status)
                    assertTrue(!first.confirmationId.isNullOrBlank())
                    assertEquals(ReplySegmentTaskStatus.CREATED, second.status)
                    val checkpoint = coordinator.nextSegmentConfirmedObservationId
                    assertTrue(!checkpoint.isNullOrBlank())
                    composer = ""
                    val previousWrites = writes.toList()
                    val fresh = confirmed.copy(capturedAtMillis = 4L)
                    if (scenario == "NEXT_SEGMENT_HISTORY_REBUILD") {
                        val original = requests.values.single()
                        assertEquals(taskId, original.originTaskId)
                        assertEquals(greetingSource != null, original.greetingSourceHash.isNotBlank())
                        coordinator.resetForRuntimeReset()
                        if (greetingSource != null) {
                            requests[original.requestKey] = original.copy(originTaskId = "", greetingSourceHash = "")
                            assertEquals(SendConfirmationResult.UNKNOWN, confirmHistory(fresh, snapshot).status)
                            requests[original.requestKey] = original.copy(originTaskId = PrivateMessagesTaskController.TASK_ID,
                                greetingSourceHash = "")
                            assertEquals(SendConfirmationResult.UNKNOWN, confirmHistory(fresh, snapshot).status)
                            requests[original.requestKey] = original
                            val wrongContact = coordinator.confirmSendTransaction(fresh, snapshot,
                                greetingSource = greetingSource.copy(platformContactId = "other-contact")
                                    .toReplySourceEvidence())
                            assertEquals(SendConfirmationResult.UNKNOWN, wrongContact.status)
                            assertEquals(previousWrites, writes)
                            assertEquals(2, sendCalls)
                        }
                        assertFalse(coordinator.isSendConfirmationPending)
                        // An absent or different durable request link must not authorize a new write.
                        val unlinked = confirmHistory(fresh, snapshot, 1L, "wrong-request")
                        assertEquals(SendConfirmationResult.UNKNOWN, unlinked.status)
                        val heldEvent = sendDiagnostics.last { it.eventType == "MESSAGE_SEND_HISTORY_HELD" }
                        assertEquals("UNKNOWN", heldEvent.result)
                        assertNull(heldEvent.taskId)
                        assertEquals(original.requestId, heldEvent.traceId)
                        assertEquals(21, heldEvent.windowId)
                        assertEquals(7L, heldEvent.pageGeneration)
                        assertFalse(coordinator.isSendConfirmationPending)
                        assertTrue(coordinator.isConversationReturnBlocked)
                        assertTrue(coordinator.needsHistoricalSendRead(snapshot))
                        assertFalse(coordinator.needsHistoricalSendRead(snapshot.copy(chatTitleText = "与其他联系人对话")))
                        assertFalse(coordinator.generateVisibleDraft(batch, snapshot, taskId = taskId))
                        assertEquals(1, modelCalls)
                        assertEquals(previousWrites, writes)
                        assertEquals(2, sendCalls)
                        val rebuilt = confirmHistory(
                            fresh.copy(capturedAtMillis = 5L, status = MessageReadStatus.OCR_FAILED,
                                messages = emptyList()), snapshot, 1L, original.requestKey)
                        assertEquals(SendConfirmationResult.WAITING, rebuilt.status)
                        val rebuildEvent = sendDiagnostics.last { it.eventType == "MESSAGE_SEND_REHYDRATED" }
                        assertEquals(taskId, rebuildEvent.taskId)
                        assertEquals(original.requestId, rebuildEvent.traceId)
                        assertEquals("WAITING", rebuildEvent.result)
                        assertEquals(21, rebuildEvent.windowId)
                        assertNull(rebuilt.finalSendConfirmationId)
                        assertTrue(coordinator.isSendConfirmationPending)
                        assertFalse(coordinator.needsHistoricalSendRead())
                        assertNull(coordinator.nextSegmentConfirmedObservationId)
                        assertEquals(previousWrites, writes)
                        assertEquals(first, segments[first.taskId])
                        assertEquals(second, segments[second.taskId])
                        assertEquals(1, modelCalls)
                        // A genuinely fresh observation, not the reconstruction batch, may advance.
                        assertEquals(SendConfirmationResult.WAITING, confirmHistory(
                            fresh.copy(capturedAtMillis = 5L), snapshot, 1L, original.requestKey).status)
                        assertEquals(previousWrites, writes)
                        assertEquals(SendConfirmationResult.WAITING, confirmHistory(
                            fresh.copy(capturedAtMillis = 6L, ocrRetryableFailure = true), snapshot,
                            1L, original.requestKey).status)
                        assertEquals(previousWrites, writes)
                        assertEquals(2, sendCalls)
                        assertEquals(SendConfirmationResult.WAITING, confirmHistory(
                            fresh.copy(capturedAtMillis = 7L), snapshot, 1L, original.requestKey).status)
                        GoldenExternalWindowInterference.requireProgressAfterReady(
                            "$taskId/$scenario", scheduler::shortestPendingDelay, scheduler::runNextShortestDelay
                        ) { sendCalls == 3 && coordinator.isSendConfirmationPending }
                        val nextOutgoing = outgoing.copy(id = "history-outgoing-second", content = secondAnswer)
                        val completed = confirmHistory(fresh.copy(
                            messages = listOf(outgoing, nextOutgoing), capturedAtMillis = 8L), snapshot,
                            1L, original.requestKey)
                        assertEquals(SendConfirmationResult.CONFIRMED, completed.status)
                        assertNotNull(completed.finalSendConfirmationId)
                        assertEquals(ReplyTaskStatus.SENT, requests[original.requestKey]?.status)
                        assertEquals(first, segments[first.taskId])
                        assertEquals(ReplySegmentTaskStatus.SENT, segments[second.taskId]?.status)
                        assertEquals(3, sendCalls)
                        assertEquals(1, modelCalls)
                        continue
                    }
                    val rejected = listOf(
                        fresh.copy(status = MessageReadStatus.OCR_FAILED, messages = emptyList()),
                        fresh.copy(messages = emptyList()),
                        fresh.copy(status = MessageReadStatus.OCR_PARTIAL, ocrFailedTargetCount = 1),
                        fresh.copy(ocrRetryableFailure = true),
                        fresh.copy(ocrAdmissionDeferred = true),
                        fresh.copy(ocrFailedTargetCount = 1),
                        fresh.copy(status = MessageReadStatus.WINDOW_STALE),
                        fresh.copy(capturedAtMillis = 3L),
                    )
                    for (invalid in rejected) {
                        val withheld = confirmHistory(invalid, snapshot)
                        assertEquals(SendConfirmationResult.WAITING, withheld.status)
                        assertNull(withheld.finalSendConfirmationId)
                        assertEquals(checkpoint, coordinator.nextSegmentConfirmedObservationId)
                        assertEquals(first, segments[first.taskId])
                        assertEquals(second, segments[second.taskId])
                        assertEquals(previousWrites, writes)
                        assertEquals(2, sendCalls)
                        assertEquals(1, modelCalls)
                    }
                    // Recreated window, even with the same title, is not permission to move
                    // the pending segment. The old receipt must stay intact until exact proof.
                    val recreatedWindow = window.copy(generation = 8L)
                    val recreated = snapshot.copy(windowGeneration = 8L,
                        messageListTarget = snapshot.messageListTarget?.copy(window = recreatedWindow),
                        inputFieldTarget = snapshot.inputFieldTarget?.copy(window = recreatedWindow))
                    val wrongWindow = confirmHistory(
                        fresh.copy(windowSessionKey = "pkg|21|8|conversation=${recreated.conversationIdentityKey()}"),
                        recreated)
                    assertEquals(SendConfirmationResult.WAITING, wrongWindow.status)
                    assertNull(wrongWindow.finalSendConfirmationId)
                    assertEquals(checkpoint, coordinator.nextSegmentConfirmedObservationId)
                    assertEquals(first, segments[first.taskId])
                    assertEquals(second, segments[second.taskId])
                    assertEquals(previousWrites, writes)
                    assertEquals(2, sendCalls)
                    assertEquals(1, modelCalls)
                    val resumed = confirmHistory(fresh.copy(capturedAtMillis = 5L), snapshot)
                    assertEquals(SendConfirmationResult.WAITING, resumed.status)
                    assertNull(resumed.finalSendConfirmationId)
                    if (scenario in setOf("NEXT_SEGMENT_READY_LOST", "NEXT_SEGMENT_USER_STOPPED")) {
                        val obscured = GoldenExternalWindowInterference.obscured(snapshot)
                        assertEquals(ChatPageKind.UNKNOWN, obscured.pageKind)
                        runtimeReady = false
                        ready = false
                        scheduler.runNext()
                        assertEquals(checkpoint, coordinator.nextSegmentConfirmedObservationId)
                        assertEquals(first, segments[first.taskId])
                        assertEquals(second, segments[second.taskId])
                        assertEquals(previousWrites, writes)
                        assertEquals(2, sendCalls)
                        if (scenario == "NEXT_SEGMENT_USER_STOPPED") {
                            val retired = scheduler.pendingCallbacks()
                            coordinator.resetForRuntimeReset()
                            assertTrue(tasks.release(lease))
                            retired.forEach { it() }
                            assertEquals(first, segments[first.taskId])
                            assertEquals(previousWrites, writes)
                            assertEquals(2, sendCalls)
                            assertEquals(1, modelCalls)
                            continue
                        }
                        runtimeReady = true
                        ready = true
                        val again = confirmHistory(fresh.copy(capturedAtMillis = 6L), snapshot)
                        assertEquals(SendConfirmationResult.WAITING, again.status)
                        assertNull(again.finalSendConfirmationId)
                    }
                    GoldenExternalWindowInterference.requireProgressAfterReady(
                        "$taskId/$scenario", scheduler::shortestPendingDelay, scheduler::runNextShortestDelay
                    ) { sendCalls == 3 && coordinator.isSendConfirmationPending }
                    assertEquals(secondAnswer, composer)
                    assertEquals(1, modelCalls)
                    val oldOnly = confirmHistory(fresh.copy(capturedAtMillis = 6L), snapshot)
                    assertEquals(SendConfirmationResult.WAITING, oldOnly.status)
                    assertNull(oldOnly.finalSendConfirmationId)
                    val nextOutgoing = outgoing.copy(id = "outgoing-second", content = secondAnswer)
                    val completed = confirmHistory(fresh.copy(
                        messages = listOf(outgoing, nextOutgoing), capturedAtMillis = 7L), snapshot)
                    if (scenario == "GROUP_SETTLEMENT_RESTART") {
                        assertEquals(SendConfirmationResult.WAITING, completed.status)
                        assertNull(completed.finalSendConfirmationId)
                        assertTrue(segments.values.all { it.status == ReplySegmentTaskStatus.SENT })
                        val originalRecords = segments.toMap()
                        val originalTask = requests.values.single()
                        val lastReceipt = requireNotNull(originalRecords.getValue(second.taskId).confirmationId)
                        val originalVisit = UnfinishedPrivateSession("source", "title", "verified",
                            requireNotNull(snapshot.conversationIdentityKey()), 1L,
                            replyRequestKey = originalTask.requestKey)
                        assertFalse(coordinator.matchesSettledPrivateVisitReceipt(originalVisit, lastReceipt))
                        assertEquals(ReplyTaskStatus.SENT_UNCONFIRMED, originalTask.status)
                        assertEquals(0, groupWrites)
                        val settledWrites = writes.toList()
                        coordinator.resetForRuntimeReset()
                        val recoveryBatch = fresh.copy(messages = emptyList(), capturedAtMillis = 8L)
                        val blocked = confirmHistory(recoveryBatch, snapshot, 1L, originalTask.requestKey)
                        assertEquals(SendConfirmationResult.UNKNOWN, blocked.status)
                        val fault = sendDiagnostics.last { it.eventType == "MESSAGE_SEND_HISTORY_HELD" }
                        assertEquals("GROUP_SETTLEMENT_UNVERIFIED", fault.reason)
                        assertEquals(taskId, fault.taskId)
                        assertEquals(originalTask.requestId, fault.traceId)
                        assertEquals(21, fault.windowId)
                        assertEquals("UNKNOWN", fault.result)
                        assertNull(blocked.finalSendConfirmationId)
                        assertTrue(coordinator.needsHistoricalSendRead(snapshot))
                        groupWriteBlocked = false
                        // The linked original visit is mandatory; duplicate or corrupt receipts
                        // must not settle even if all statuses say SENT.
                        assertEquals(SendConfirmationResult.UNKNOWN, confirmHistory(
                            recoveryBatch, snapshot, 1L, "wrong-request").status)
                        val last = originalRecords.getValue(second.taskId)
                        val corrupted = listOf(
                            last.copy(confirmationId = first.confirmationId),
                            last.copy(segmentContentHash = "bad-hash"),
                            last.copy(sendRequestKey = "wrong-request")
                        )
                        for (bad in corrupted) {
                            segments[second.taskId] = bad
                            assertEquals(SendConfirmationResult.UNKNOWN, confirmHistory(
                                recoveryBatch, snapshot, 1L, originalTask.requestKey).status)
                            assertEquals(0, groupWrites)
                        }
                        segments[second.taskId] = last
                        val recovered = confirmHistory(recoveryBatch, snapshot, 1L, originalTask.requestKey)
                        assertEquals(SendConfirmationResult.CONFIRMED, recovered.status)
                        assertEquals(lastReceipt, recovered.finalSendConfirmationId)
                        val settlement = sendDiagnostics.last { it.eventType == "MESSAGE_SEND_COMPLETED" }
                        assertEquals(taskId, settlement.taskId)
                        assertEquals(originalTask.requestId, settlement.traceId)
                        assertEquals("CONFIRMED", settlement.result)
                        assertEquals("HISTORICAL_ALL_SEGMENTS_CONFIRMED", settlement.reason)
                        assertEquals(fault.requestGeneration, settlement.requestGeneration)
                        assertEquals(ReplyTaskStatus.SENT, requests[originalTask.requestKey]?.status)
                        assertEquals(1, groupWrites)
                        assertEquals(greetingSource == null,
                            coordinator.matchesSettledPrivateVisitReceipt(originalVisit, lastReceipt))
                        assertFalse(coordinator.matchesSettledPrivateVisitReceipt(originalVisit, requireNotNull(first.confirmationId)))
                        assertFalse(coordinator.matchesSettledPrivateVisitReceipt(
                            originalVisit.copy(replyRequestKey = "f".repeat(64)), lastReceipt))
                        assertFalse(coordinator.matchesSettledPrivateVisitReceipt(
                            originalVisit.copy(verifiedKey = null), lastReceipt))
                        val ledgerRepository = InMemoryContactMessageLedgerRepository()
                        assertEquals(ContactSendRecordStatus.RECORDED, ContactMessageLedger(ledgerRepository)
                            .recordSuccessfulSend("settlement-contact", recovered.finalSendConfirmationId).status)
                        coordinator.resetForRuntimeReset()
                        val replay = confirmHistory(recoveryBatch.copy(capturedAtMillis = 9L),
                            snapshot, 1L, originalTask.requestKey)
                        assertEquals(SendConfirmationResult.CONFIRMED, replay.status)
                        assertEquals(lastReceipt, replay.finalSendConfirmationId)
                        val count = ContactMessageLedger(ledgerRepository)
                            .recordSuccessfulSend("settlement-contact", replay.finalSendConfirmationId)
                        assertEquals(ContactSendRecordStatus.DUPLICATE, count.status)
                        assertEquals(1, groupWrites)
                        assertEquals(originalRecords, segments)
                        assertEquals(settledWrites, writes)
                        assertEquals(3, sendCalls)
                        assertEquals(1, modelCalls)
                        assertFalse(coordinator.isConversationReturnBlocked)
                        continue
                    }
                    assertEquals(SendConfirmationResult.CONFIRMED, completed.status)
                    assertTrue(!completed.finalSendConfirmationId.isNullOrBlank())
                    assertFalse(coordinator.isSendConfirmationPending)
                    assertEquals(first, segments[first.taskId])
                    assertEquals(ReplySegmentTaskStatus.SENT, segments[second.taskId]?.status)
                    assertEquals(3, sendCalls)
                    assertEquals(1, modelCalls)
                    continue
                }
                assertEquals(SendConfirmationResult.CONFIRMED, result.status)
                assertTrue(!result.finalSendConfirmationId.isNullOrBlank())
                assertFalse(coordinator.isSendConfirmationPending)
                assertEquals(if (scenario == "SEND_UNKNOWN") 1 else 2, sendCalls)
            }
        }

        fun verifyPrivateBoundHistoricalDetailRecovery(
            historicalRead: Boolean = false, historicalLinkAvailable: Boolean = false,
            settledReturn: Boolean = false, realSegmentContinuation: Boolean = false
        ) {
            val receipt = "settled-original-detail-receipt"
            val verifiedKey = ChatSessionManagementPolicy.stableSessionKeyForVerifiedContact("verified-private-contact")
            val contactRepository = InMemoryContactMessageLedgerRepository()
            if (settledReturn) assertEquals(ContactSendRecordStatus.RECORDED,
                ContactMessageLedger(contactRepository).recordSuccessfulSend(verifiedKey, receipt).status)
            var savedCheckpoint: PrivateMessagesTraversalCheckpoint? = null
            val checkpointRepository = object : PrivateMessagesTraversalCheckpointRepository {
                override fun load(nowEpochMs: Long) = savedCheckpoint
                override fun save(checkpoint: PrivateMessagesTraversalCheckpoint) { savedCheckpoint = checkpoint }
                override fun clear() { savedCheckpoint = null }
            }
            var historicalHeld = false
            var realHistory: HistoricalSegmentRuntimeFixture? = null
            var historicalConversation: String? = null
            val originalRequestKey = "a".repeat(64)
            var historicalRechecks = 0
            val scheduler = SharedRuntimeTestScheduler()
            val coordinator = TaskCoordinator(UiOperationOwnershipCoordinator())
            val diagnostics = mutableListOf<RunDiagnosticInput>()
            val manager = UnifiedRecoveryTransactionManager({ 0L }, onDiagnosticLog = { diagnostics.add(it) })
            val logs = ArrayList<String>()
            val port = FakeChatPort().apply {
                sessionRunEnabled = true
                verifiedMessageWorkAreaNavigationSupported = true
                observedDetailIdentityEnabled = true
                page = chatDetailSnapshot(windowGeneration = 6L).copy(windowGeneration = 6L)
            }
            val runtime = AiReplyObservationRuntime(
                scheduler = scheduler, sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
                chatPagePort = port, chatMessagePort = port, chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
                gesturePolicy = NoOpGestureApi, taskCoordinator = coordinator,
                recoveryTransactionManager = manager, targetPackage = { "com.immomo.momo" },
                isAiReplyActive = { true }, onLog = logs::add,
                privateMessagesCheckpointRepository = if (settledReturn || realSegmentContinuation) checkpointRepository else null,
                contactMessageLedgerRepository = contactRepository,
                isConversationDraftPending = { realHistory?.draft?.isConversationReturnBlocked ?: historicalHeld },
                isSendConfirmationPending = { realHistory?.draft?.isSendConfirmationPending == true },
                isHistoricalSendReadPending = { snapshot ->
                    realHistory?.draft?.needsHistoricalSendRead(snapshot) ?:
                        (historicalHeld && (snapshot == null || snapshot.conversationIdentityKey() == historicalConversation))
                },
                observedPrivateJournalAdmitted = { batch, page, openedAt, key ->
                    realHistory?.draft?.observedPrivateJournalAdmitted(batch, page, openedAt, key) ?:
                        (historicalHeld && historicalLinkAvailable && key == originalRequestKey)
                },
                privateSettledVisitReceiptMatches = { visit, sendReceipt ->
                    realHistory?.draft?.matchesSettledPrivateVisitReceipt(visit, sendReceipt) == true
                },
                onRecoveredPrivateSendTransaction = { batch, page, openedAt, key ->
                    assertTrue(historicalHeld && historicalLinkAvailable)
                    assertEquals(originalRequestKey, key)
                    historicalRechecks++
                    realHistory?.draft?.confirmSendTransaction(batch, page, openedAt, key) ?:
                        if (settledReturn) {
                            historicalHeld = false
                            ReplySendTransactionOutcome(SendConfirmationResult.CONFIRMED, receipt)
                        } else ReplySendTransactionOutcome(SendConfirmationResult.UNKNOWN, null)
                },
                inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
                fullInspectionDebounceMs = 300L, regionRefreshDebounceMs = 500L
            )
            assertTrue(runtime.preparePageSelectedStartup(PrivateMessagesTaskController.TASK_ID))
            assertTrue(runtime.javaClass.getDeclaredMethod(
                "claimTaskOwnership", String::class.java, String::class.java, Boolean::class.javaPrimitiveType
            ).apply { isAccessible = true }.invoke(
                runtime, PrivateMessagesTaskController.TASK_ID, "fixture: parent route admitted", false
            ) as Boolean)
            var original = port.page
            observeRecovery(runtime)
            observeRecovery(runtime)
            assertTrue(logs.any { it.contains("OBSERVED_PRIVATE_CHAT_BOUND") })
            observeRecovery(runtime)
            assertTrue(port.observedDetailTarget != null)
            val identityLease = coordinator.currentLease()
            val identityReads = port.messageReads
            port.observedIdentityNavigationPending = true
            port.page = original.copy(packageName = "", pageKind = ChatPageKind.UNKNOWN,
                scannedNodeCount = 0, messageListCount = 0, editableInputCount = 0,
                sendActionCount = 0, messageRelatedViewIdCount = 0, chatTitleText = null,
                messageListTarget = null, inputFieldTarget = null)
            observeRecovery(runtime)
            assertNull(manager.snapshot(PrivateMessagesTaskController.TASK_ID))
            assertEquals(identityLease, coordinator.currentLease())
            assertEquals(identityReads, port.messageReads)
            assertTrue(logs.any { it.contains("IDENTITY_NAVIGATION_OBSERVATION_HELD") })
            port.observedIdentityNavigationPending = false
            val originalVisit = requireNotNull(port.observedDetailTarget).visitToken
            // Returning from a retryable ID read is navigation evidence only. A recreated
            // window must be rebound to the same visit before another capture can start.
            original = chatDetailSnapshot(windowGeneration = 7L).copy(windowGeneration = 7L)
            port.page = original
            port.observedDetailOutcome = ContactIdentityCaptureOutcome.waiting(ContactIdentityCaptureRequestResult.RETRY_LATER)
            port.observedDetailReturnPending = true
            observeRecovery(runtime)
            assertFalse(port.observedDetailReturnPending)
            assertTrue(logs.any { it.contains("OBSERVED_PRIVATE_CHAT_IDENTITY_RETRY") })
            assertFalse(logs.any { it.contains("OBSERVED_PRIVATE_BUSINESS_ADMITTED") })
            assertEquals(identityReads, port.messageReads)
            assertEquals(identityLease, coordinator.currentLease())
            observeRecovery(runtime)
            assertEquals(originalVisit, port.observedDetailTarget?.visitToken)
            assertEquals(7L, port.observedDetailTarget?.sourceWindow()?.generation)
            port.observedDetailOutcome = ContactIdentityCaptureOutcome.completed(ContactRowIdentity(
                snapshotId = "verified-profile", temporaryUserId = "row",
                contactId = "verified-private-contact", confidence = ContactIdentityConfidence.PLATFORM_ID_VERIFIED
            ))
            port.observedDetailReturnPending = true
            observeRecovery(runtime)
            assertTrue(logs.any { it.contains("OBSERVED_PRIVATE_BUSINESS_ADMITTED") })
            val gate = recoveryWriteGate(runtime, coordinator, PrivateMessagesTaskController.TASK_ID)
            assertTrue(gate.permits(UiWriteScope.AI_COMPOSER))
            historicalConversation = original.conversationIdentityKey()
            if (historicalLinkAvailable) {
                val executor = AiReplyObservationRuntime::class.java.getDeclaredField("privateMessagesTraversalTaskExecutor")
                    .apply { isAccessible = true }.get(runtime) as PrivateMessagesTraversalTaskExecutor
                assertTrue(executor.recordVerifiedVisitReplyRequestKey(originalRequestKey))
                if (realSegmentContinuation) {
                    val visit = requireNotNull(executor.currentUnfinishedSession())
                    val history = HistoricalSegmentRuntimeFixture(original, originalRequestKey, visit.openedAtMillis,
                        PrivateMessagesTaskController.TASK_ID, coordinator, null) {
                        gate.permits(UiWriteScope.AI_COMPOSER)
                    }
                    realHistory = history
                    port.detailSearchBatchOverride = { history.batch() }
                    assertEquals(SendConfirmationResult.UNKNOWN, history.draft.confirmSendTransaction(
                        history.batch(), original, visit.openedAtMillis, "wrong-request").status)
                    history.assertNotSent()
                }
            }
            historicalHeld = historicalRead
            assertTrue(requestRecovery(runtime, PrivateMessagesTaskController.TASK_ID, "OBSERVED_DETAIL_DEPARTED"))
            assertReplyWritesBlocked(gate, coordinator, UiWriteScope.AI_COMPOSER)
            val pending = requireNotNull(manager.snapshot(PrivateMessagesTaskController.TASK_ID))
            assertEquals(ChatDetailRecoveryRouteAdapter {}.routeId, pending.routeId)
            val decision = diagnostics.single { it.result == "RECOVERY_ROUTE_SELECTED" }
            assertEquals("READING_SESSION", decision.previousState)
            assertEquals(pending.routeId, decision.currentState)
            assertEquals("OBSERVED_DETAIL_DEPARTED", decision.reason)
            assertTrue(decision.inputOriginEvidence.orEmpty().contains("checkpointSaved=true"))
            val readsBeforeRecovery = port.messageReads
            port.page = original.copy(chatTitleText = "与Different Contact对话")
            observeRecovery(runtime)
            assertEquals(pending.checkpointId, manager.snapshot(PrivateMessagesTaskController.TASK_ID)?.checkpointId)
            assertEquals(0, port.navigateBackCalls)
            port.page = original
            observeRecovery(runtime)
            assertTrue(manager.snapshot(PrivateMessagesTaskController.TASK_ID) != null)
            assertEquals(readsBeforeRecovery, port.messageReads)
            assertFalse(diagnostics.any { it.result == "STRUCTURE_READ_STARTED" })
            val samplesBeforeRecoveryRead = port.persistedChatSamples
            observeRecovery(runtime)
            assertNull(manager.snapshot(PrivateMessagesTaskController.TASK_ID))
            assertTrue(port.messageReads > readsBeforeRecovery)
            assertTrue(diagnostics.any { it.result == "STRUCTURE_READ_STARTED" && it.traceId == decision.traceId })
            assertTrue(diagnostics.any { it.result == "STRUCTURE_READ_VALIDATED_SUCCESS" && it.traceId == decision.traceId })
            assertTrue(gate.permits(UiWriteScope.AI_COMPOSER))
            assertTrue(logs.any { it.contains("AI 聊天详情恢复[RECOVERY_VERIFIED]") })
            assertEquals(PrivateMessagesTaskController.TASK_ID, coordinator.currentLease()?.taskId)
            assertEquals(0, port.navigateBackCalls)
            if (realSegmentContinuation) {
                val history = requireNotNull(realHistory)
                assertTrue(historicalRechecks > 0)
                assertEquals(0, ContactMessageLedger(contactRepository).successfulSendCount(verifiedKey))
                history.continueThroughRuntime(runtime, original)
                val checkpoint = requireNotNull(savedCheckpoint)
                assertEquals(history.receipt(), checkpoint.lastSuccessfulTaskId)
                assertEquals(originalRequestKey, checkpoint.unfinishedSessions.single().replyRequestKey)
                assertEquals(1, ContactMessageLedger(contactRepository).successfulSendCount(verifiedKey))
                assertTrue(logs.any { it.contains("PRIVATE_COMPLETION RETURN_PENDING") })
                assertEquals(0, port.navigateBackCalls)
                // Re-entering the same confirmed chat does not create a second receipt or count.
                handleGreetingTestBatch(runtime, history.batch(16L, includeSecond = true), original)
                assertEquals(1, ContactMessageLedger(contactRepository).successfulSendCount(verifiedKey))
                assertEquals(1, history.sent.size)
                return
            }
            if (settledReturn) {
                // Real completion handling has consumed the historical receipt, but Back
                // has not happened. The checkpoint must still own the original request.
                assertTrue(historicalRechecks > 0)
                assertFalse(historicalHeld)
                val checkpoint = requireNotNull(savedCheckpoint)
                assertEquals(receipt, checkpoint.lastSuccessfulTaskId)
                assertEquals(originalRequestKey, checkpoint.unfinishedSessions.single().replyRequestKey)
                assertEquals(verifiedKey, checkpoint.unfinishedSessions.single().verifiedKey)
                assertEquals(1, ContactMessageLedger(contactRepository).successfulSendCount(verifiedKey))
                assertTrue(logs.any { it.contains("PRIVATE_COMPLETION RETURN_PENDING") })
                assertTrue(logs.any { it.contains("PAIRED_QUOTA[HISTORICAL_RECEIPT_NO_NEW_CREDIT]") })
                // A confirmed historical receipt can reach RETURN_PENDING without another
                // sample write. Neither its normal settlement nor absent capture is an error.
                assertEquals(samplesBeforeRecoveryRead, port.persistedChatSamples)
                val sampleSettlement = logs.single {
                    it.startsWith("PRIVATE_COMPLETION HISTORICAL_SAMPLE_SETTLEMENT;")
                }
                assertTrue(sampleSettlement.contains("receiptReused=true;repeatArchiveRequired=false"))
                assertEquals(com.freedom.core.logging.RunLogLevel.INFO,
                    com.freedom.core.logging.RunLogBudgetPolicy.inferLevel(sampleSettlement))
                val settlementEvent = com.freedom.core.logging.RunLogBudgetPolicy.toEvent(
                    sampleSettlement, "synthetic-run", 1L, 1L, 1L)
                assertNull(com.freedom.core.logging.RunIncidentEvidencePolicy.triggerLevel(settlementEvent))
                assertFalse(logs.any { it.contains("CHAT_SAMPLE_NOT_PERSISTED") })
                assertFalse(logs.any { it.contains("CHAT_SAMPLE_CALL_FAILED") })
                for (captureState in logs.filter { it.startsWith("PRIVATE_COMPLETION SAMPLE_CAPTURE_STATUS;") }) {
                    assertEquals(com.freedom.core.logging.RunLogLevel.INFO,
                        com.freedom.core.logging.RunLogBudgetPolicy.inferLevel(captureState))
                    val captureEvent = com.freedom.core.logging.RunLogBudgetPolicy.toEvent(
                        captureState, "synthetic-run", 2L, 2L, 2L)
                    assertNull(com.freedom.core.logging.RunIncidentEvidencePolicy.triggerLevel(captureEvent))
                }
                assertFalse(logs.any { it.contains("PAIRED_QUOTA[RECEIPT_RETAINED]") })
                assertFalse(logs.any { it.contains("PAIRED_QUOTA[COUNT]") })
                return
            }
            if (historicalRead) {
                assertTrue(logs.any { it.contains("AI 历史事务恢复[PAGE_VERIFIED_ONLY]") })
                // A missing link blocks the matcher, not the read. An exact linked visit
                // with unresolved send evidence retries the same read, not page recovery.
                assertTrue(logs.any { it.contains("AI 历史事务读取[READ_ONLY_RECHECK]") })
                if (historicalLinkAvailable) {
                    assertTrue(historicalRechecks > 0)
                    assertTrue(logs.any { it.contains("UNKNOWN_PROOF_ONLY") })
                } else {
                    assertEquals(0, historicalRechecks)
                    assertTrue(logs.any { it.contains("AI 历史事务读取[ORIGINAL_JOURNAL_WAIT]") })
                }
                assertTrue(logs.any { it.contains("READ_ONLY_RETRY_SCHEDULED") })
                val readCount = port.messageReads
                val recheckCount = historicalRechecks
                observeRecovery(runtime)
                assertTrue(port.messageReads > readCount)
                if (historicalLinkAvailable) assertTrue(historicalRechecks > recheckCount)
                assertNull(manager.snapshot(PrivateMessagesTaskController.TASK_ID))
                assertEquals(0, port.navigateBackCalls)
                assertTrue(historicalHeld)
            }
        }

        fun verifyGreetingDetailSilentRecoveryRetainsVisit(realSegmentContinuation: Boolean = false) {
            val scheduler = SharedRuntimeTestScheduler()
            val coordinator = TaskCoordinator(UiOperationOwnershipCoordinator())
            val diagnostics = mutableListOf<RunDiagnosticInput>()
            val manager = UnifiedRecoveryTransactionManager({ 0L }, onDiagnosticLog = { diagnostics.add(it) })
            val logs = ArrayList<String>()
            val port = greetingDraftTestPort().apply {
                page = chatDetailSnapshot(windowGeneration = 6L).copy(windowGeneration = 6L)
                deferNextStructureRead = true
            }
            var realHistory: HistoricalSegmentRuntimeFixture? = null
            val checkpoint = MomoSayHiTraversalCheckpointRecord(emptySet(), emptySet(), emptyMap(), false, false)
            val repository = object : MomoSayHiTraversalCheckpointRepository {
                override fun load(nowEpochMs: Long) = checkpoint
                override fun save(checkpoint: MomoSayHiTraversalCheckpointRecord) = Unit
                override fun clear() = Unit
            }
            val runtime = AiReplyObservationRuntime(
                scheduler = scheduler, sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
                chatPagePort = port, chatMessagePort = port, chatSessionManagementPort = port,
                gesturePolicy = NoOpGestureApi, taskCoordinator = coordinator,
                receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(
                    port, repository,
                    onRecoveredGreetingSendTransaction = { batch, page, source ->
                        realHistory?.draft?.confirmSendTransaction(batch, page,
                            greetingSource = source.toReplySourceEvidence()) ?:
                            ReplySendTransactionOutcome(SendConfirmationResult.NOT_PENDING)
                    }
                ), recoveryTransactionManager = manager,
                targetPackage = { "com.immomo.momo" }, isAiReplyActive = { true }, onLog = logs::add,
                isConversationDraftPending = { realHistory?.draft?.isConversationReturnBlocked == true },
                isSendConfirmationPending = { realHistory?.draft?.isSendConfirmationPending == true },
                isHistoricalSendReadPending = { page -> realHistory?.draft?.needsHistoricalSendRead(page) == true },
                inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
                fullInspectionDebounceMs = 300L, regionRefreshDebounceMs = 500L
            )
            val flow = activateGreetingTestFlow(runtime)
            val original = port.page
            readGreetingTestMessages(runtime, original)
            val binding = requireNotNull(flow.greetingChatBinding)
            val originalLease = coordinator.currentLease()
            val gate = recoveryWriteGate(runtime, coordinator, ReceivedGreetingsTaskController.TASK_ID)
            assertTrue(gate.permits(UiWriteScope.VERIFIED_GREETING_COMPOSER))
            if (realSegmentContinuation) {
                val source = GreetingReplySource(binding.rowKeyHash, binding.contactId)
                val history = HistoricalSegmentRuntimeFixture(original, "b".repeat(64), 1L,
                    ReceivedGreetingsTaskController.TASK_ID, coordinator, source) {
                    gate.permits(UiWriteScope.VERIFIED_GREETING_COMPOSER)
                }
                realHistory = history
                port.detailSearchBatchOverride = { history.batch() }
                assertEquals(SendConfirmationResult.UNKNOWN, history.draft.confirmSendTransaction(
                    history.batch(), original, greetingSource = source.copy(rowKeyHash = "wrong-row")
                        .toReplySourceEvidence()).status)
                history.assertNotSent()
            } else {
                flow.retainConfirmedGreetingSend(binding, "verified-receipt")
                requireNotNull(flow.confirmedGreetingSend).sendJournalSaved = true
            }
            port.page = GoldenExternalWindowInterference.obscured(original)
            assertTrue(requestRecovery(runtime, ReceivedGreetingsTaskController.TASK_ID, "PAGE_ROUTE_CHANGED"))
            assertReplyWritesBlocked(gate, coordinator, UiWriteScope.VERIFIED_GREETING_COMPOSER)
            val pending = requireNotNull(manager.snapshot(ReceivedGreetingsTaskController.TASK_ID))
            assertEquals(ChatDetailRecoveryRouteAdapter {}.routeId, pending.routeId)
            assertEquals(binding, flow.greetingChatBinding)
            val decision = diagnostics.single { it.result == "RECOVERY_ROUTE_SELECTED" }
            assertEquals(pending.routeId, decision.currentState)
            assertEquals("PAGE_ROUTE_CHANGED", decision.reason)
            assertTrue(decision.inputOriginEvidence.orEmpty().contains("checkpointSaved=true"))
            assertFalse(flow.isActive)
            if (realSegmentContinuation) assertNull(flow.confirmedGreetingSend)
            else assertEquals("verified-receipt", flow.confirmedGreetingSend?.confirmationId)
            // Deliver and actually execute the retired async callback while recovery owns
            // the checkpoint. Enqueuing alone is not evidence that it was rejected.
            assertTrue(port.hasDeferredStructureRead())
            port.completeDeferredStructureRead()
            assertTrue(scheduler.hasPendingDelay(0L))
            scheduler.drainImmediateTasks()
            assertEquals(0, port.greetingDetailCompletionCalls)
            assertEquals(0, port.greetingSendJournalWrites)
            assertFalse(diagnostics.any { it.result?.startsWith("STRUCTURE_READ_VALIDATED_") == true })
            assertEquals(pending.checkpointId, manager.snapshot(ReceivedGreetingsTaskController.TASK_ID)?.checkpointId)
            // A positively recognized list may change the destination, but a
            // later return to the exact original detail must rebind again.
            port.page = original.copy(
                pageKind = ChatPageKind.NON_CHAT, activityClass = "GreetingListActivity",
                chatTitleText = null, inputFieldTarget = null, messageListTarget = null,
                windowGeneration = 7L
            )
            port.receivedGreetingsCheckpointFingerprint = "verified-greeting-list"
            observeRecovery(runtime)
            val listRoute = requireNotNull(manager.snapshot(ReceivedGreetingsTaskController.TASK_ID))
            assertEquals(ReceivedGreetingsRecoveryRouteAdapter {}.routeId, listRoute.routeId)
            assertEquals(pending.checkpointId, listRoute.checkpointId)
            port.receivedGreetingsCheckpointFingerprint = null
            port.page = original
            observeRecovery(runtime)
            val reboundRoute = requireNotNull(manager.snapshot(ReceivedGreetingsTaskController.TASK_ID))
            assertEquals(ChatDetailRecoveryRouteAdapter {}.routeId, reboundRoute.routeId)
            assertEquals(pending.checkpointId, reboundRoute.checkpointId)
            assertFalse(flow.isActive)
            port.page = original.copy(chatTitleText = "与Different Contact对话")
            observeRecovery(runtime)
            assertFalse(flow.isActive)
            assertEquals(pending.checkpointId, manager.snapshot(ReceivedGreetingsTaskController.TASK_ID)?.checkpointId)
            assertEquals(0, port.greetingDetailCompletionCalls)
            port.page = original
            observeRecovery(runtime)
            assertFalse(flow.isActive)
            assertTrue(manager.snapshot(ReceivedGreetingsTaskController.TASK_ID) != null)
            // Keep delivery deferred so the assertions observe rebind, not a later send-return callback.
            assertFalse(diagnostics.any { it.result == "STRUCTURE_READ_STARTED" })
            port.deferNextStructureRead = true
            requireSilentRecovery(runtime, scheduler, "GREETING_ORIGINAL_VISIT") {
                flow.isActive && port.hasDeferredStructureRead()
            }
            assertTrue(flow.isActive)
            assertNull(manager.snapshot(ReceivedGreetingsTaskController.TASK_ID))
            assertTrue(gate.permits(UiWriteScope.VERIFIED_GREETING_COMPOSER))
            val rebound = requireNotNull(flow.greetingChatBinding)
            assertEquals(binding.contactId, rebound.contactId)
            assertEquals(binding.rowKeyHash, rebound.rowKeyHash)
            assertEquals(binding.windowSessionKey, rebound.windowSessionKey)
            assertTrue(binding.visitToken != rebound.visitToken)
            assertEquals(originalLease, coordinator.currentLease())
            if (realSegmentContinuation) assertNull(flow.confirmedGreetingSend)
            else {
                assertEquals("verified-receipt", flow.confirmedGreetingSend?.confirmationId)
                assertTrue(flow.confirmedGreetingSend?.sendJournalSaved == true)
            }
            assertTrue(logs.any { it.contains("GREETING_DETAIL_RECOVERY_VERIFIED") })
            assertTrue(port.hasDeferredStructureRead())
            assertTrue(diagnostics.any { it.result == "STRUCTURE_READ_STARTED" && it.traceId == decision.traceId })
            assertFalse(diagnostics.any { it.result == "STRUCTURE_READ_VALIDATED_SUCCESS" })
            assertEquals(0, port.greetingDetailCompletionCalls)
            // Deliver the newly requested read; the existing receipt is already durable.
            // Drain the immediate callback queue, not the delayed recovery/navigation timers.
            val samplesBeforeResume = port.persistedChatSamples
            port.completeDeferredStructureRead()
            assertTrue(scheduler.hasPendingDelay(0L))
            scheduler.drainImmediateTasks()
            assertTrue("Fresh validated read missing; events=${diagnostics.map { it.result }}; logs=${logs.takeLast(12)}",
                diagnostics.any { it.result == "STRUCTURE_READ_VALIDATED_SUCCESS" && it.traceId == decision.traceId })
            assertEquals(1, diagnostics.count { it.result == "STRUCTURE_READ_VALIDATED_SUCCESS" && it.traceId == decision.traceId })
            if (realSegmentContinuation) {
                val history = requireNotNull(realHistory)
                assertEquals(0, port.greetingDetailCompletionCalls)
                assertEquals(0, port.greetingSendJournalWrites)
                port.greetingDetailReturnAccepted = false
                history.continueThroughRuntime(runtime, original)
                assertEquals(history.receipt(), flow.confirmedGreetingSend?.confirmationId)
                assertEquals(1, port.greetingSendJournalWrites)
                assertEquals(0, port.greetingDetailSuccessfulCompletions)
                port.greetingDetailReturnAccepted = true
                handleGreetingTestBatch(runtime, history.batch(16L, includeSecond = true), original)
                assertEquals(1, port.greetingDetailSuccessfulCompletions)
                assertEquals(1, port.greetingSendJournalWrites)
                assertEquals(1, history.sent.size)
                return
            }
            assertEquals(samplesBeforeResume + 1, port.persistedChatSamples)
            assertEquals(1, port.greetingDetailCompletionCalls)
            assertEquals(1, port.greetingDetailSuccessfulCompletions)
            assertEquals(0, port.greetingSendJournalWrites)
        }

        fun verifyRetryablePrivateIdentityNavigationRetainsOriginalVisit() {
            val scheduler = SharedRuntimeTestScheduler()
            val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
            val manager = UnifiedRecoveryTransactionManager({ 0L })
            val logs = ArrayList<String>()
            val candidate = sessionCandidate(completeBoundaryEvidence = true)
            val inbox = chatDetailSnapshot().copy(
                activityClass = "com.immomo.momo.maintab.MaintabActivity",
                pageKind = ChatPageKind.CHAT_LIST, scannedNodeCount = 80,
                editableInputCount = 0, messageListCount = 0, sendActionCount = 0,
                messageRelatedViewIdCount = 0, hasChatTab = true, chatTitleText = null,
                messageListTarget = null, inputFieldTarget = null,
                chatListViewport = ScreenRect(0, 120, 720, 1480),
                chatListCandidates = listOf(candidate), windowGeneration = 1L
            )
            val detail = chatDetailSnapshot()
            val unknown = detail.copy(packageName = "", activityClass = "ProfileActivity",
                pageKind = ChatPageKind.UNKNOWN, scannedNodeCount = 0,
                messageListCount = 0, editableInputCount = 0, sendActionCount = 0,
                messageRelatedViewIdCount = 0, chatTitleText = null,
                messageListTarget = null, inputFieldTarget = null)
            val port = FakeChatPort().apply {
                sessionRunEnabled = true
                resolvedTapBounds = candidate.rowBounds
                // First avatar attempt is definitely retryable and stays on the source.
                identityCaptureOutcomeOverride = ContactIdentityCaptureOutcome.waiting(ContactIdentityCaptureRequestResult.RETRY_LATER)
                page = inbox
            }
            val runtime = AiReplyObservationRuntime(
                scheduler = scheduler, sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
                chatPagePort = port, chatMessagePort = port, chatSessionManagementPort = port,
                receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
                gesturePolicy = object : TestGestureApi {
                    override fun execute(command: GestureIntentRequest, listener: GestureExecutionListener): GestureSubmission {
                        if (command.kind == GestureKind.TAP) port.page = detail
                        listener.onResult(GestureExecutionResult(command.id, GestureExecutionStatus.COMPLETED))
                        return GestureSubmission.ACCEPTED
                    }
                },
                taskCoordinator = tasks, recoveryTransactionManager = manager,
                targetPackage = { "com.immomo.momo" }, isAiReplyActive = { true }, onLog = logs::add,
                inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
                fullInspectionDebounceMs = 300L, regionRefreshDebounceMs = 500L
            )
            startPrivateRunFixture(runtime)
            runUntil(scheduler, 180) { port.identityCaptureRequests > 0 }
            val task = PrivateMessagesTaskController.TASK_ID
            val lease = requireNotNull(tasks.currentLease())
            assertEquals(task, lease.taskId)
            val initialAttempts = port.identityCaptureRequests
            val initialInspections = port.fullInspections
            assertEquals(0, port.persistedChatSamples)
            assertNull(manager.snapshot(task))
            assertTrue("RETRY_LATER must arrange a fresh source observation without an event",
                scheduler.hasPendingDelay(500L))
            assertTrue(logs.any { it.contains("PRIVATE_IDENTITY_RECHECK_SCHEDULED request=RETRY_LATER") })
            port.identityCaptureOutcomeOverride =
                ContactIdentityCaptureOutcome.waiting(ContactIdentityCaptureRequestResult.IN_PROGRESS)
            port.privateIdentityNavigationPageOnRequest = unknown
            scheduler.runNextWithDelay(500L)
            scheduler.drainImmediateTasks()
            assertTrue(port.fullInspections > initialInspections)
            assertTrue(port.identityCaptureRequests > initialAttempts)
            assertEquals(lease, tasks.currentLease())
            assertEquals(0, port.persistedChatSamples)
            assertNull(manager.snapshot(task))
            val reads = port.messageReads
            port.page = GoldenExternalWindowInterference.obscured(detail)
            observeRecovery(runtime)
            port.page = unknown.copy(packageName = "com.immomo.momo", scannedNodeCount = 8, windowGeneration = 3L)
            observeRecovery(runtime)
            assertNull(manager.snapshot(task))
            assertEquals(lease, tasks.currentLease())
            assertEquals(reads, port.messageReads)
            assertEquals(0, port.navigateBackCalls)
            assertEquals(0, port.persistedChatSamples)
            assertTrue(logs.any { it.contains("IDENTITY_NAVIGATION_OBSERVATION_HELD task=$task") })
            assertFalse(runtime.isObservedPrivateRecoveryPending())
            assertReplyWritesBlocked(recoveryWriteGate(runtime, tasks, task, PageRuntimeLifecycle.UNCLASSIFIED),
                tasks, UiWriteScope.AI_COMPOSER)

            // A new-generation verified return must reach the original receipt consumer.
            port.privateIdentityNavigationPageOnRequest = null
            port.pendingPrivateIdentityCandidate = null
            port.pendingIdentityReturnReinspection = true
            port.identityCaptureOutcomeOverride = ContactIdentityCaptureOutcome.completed(ContactRowIdentity(
                snapshotId = "identity-profile-return", temporaryUserId = "row",
                contactId = "verified-private-contact", confidence = ContactIdentityConfidence.PLATFORM_ID_VERIFIED
            ))
            port.page = chatDetailSnapshot(windowGeneration = 2L).copy(windowGeneration = 2L)
            requireSilentRecovery(runtime, scheduler, "PRIVATE_IDENTITY_RETURN") {
                !port.pendingIdentityReturnReinspection && port.messageReads > reads
            }
            assertNull(manager.snapshot(task))
            assertFalse(port.pendingIdentityReturnReinspection)
            assertTrue(port.messageReads > reads)
            assertTrue(logs.any { it.contains("IDENTITY_RETURN_CONFIRMED") })
            assertTrue(recoveryWriteGate(runtime, tasks, task).permits(UiWriteScope.AUTONOMOUS_GESTURE))
            // A stale pending transaction from a different row cannot protect this visit.
            port.pendingPrivateIdentityCandidate = sessionCandidate(rowIndex = 99, nameText = "Other")
            port.page = unknown
            observeRecovery(runtime)
            assertTrue(manager.snapshot(task) != null)
            assertReplyWritesBlocked(recoveryWriteGate(runtime, tasks, task), tasks, UiWriteScope.AI_COMPOSER)
        }

        fun verifySilentGreetingIdentityNavigationRetainsOriginalVisit() {
            val scheduler = SharedRuntimeTestScheduler()
            val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
            val manager = UnifiedRecoveryTransactionManager({ 0L })
            val logs = ArrayList<String>()
            val port = greetingDraftTestPort().apply {
                receivedGreetingsTraversalStatusValue = ReceivedGreetingsTraversalStatus.NAVIGATING
                greetingIdentityNavigationPending = true
            }
            val runtime = AiReplyObservationRuntime(
                scheduler = scheduler, sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
                chatPagePort = port, chatMessagePort = port, chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
                gesturePolicy = NoOpGestureApi, taskCoordinator = tasks, recoveryTransactionManager = manager,
                targetPackage = { "com.immomo.momo" }, isAiReplyActive = { true }, onLog = logs::add,
                inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
                fullInspectionDebounceMs = 300L, regionRefreshDebounceMs = 500L
            )
            val flow = activateGreetingTestFlow(runtime)
            val task = ReceivedGreetingsTaskController.TASK_ID
            val lease = requireNotNull(tasks.currentLease())
            val profile = port.page.copy(
                activityClass = "com.immomo.momo.personalprofile.presentation.activity.PersonalProfileActivityK",
                pageKind = ChatPageKind.NON_CHAT, chatTitleText = null,
                messageListTarget = null, inputFieldTarget = null, windowGeneration = 5L
            )
            val unknown = profile.copy(packageName = "", pageKind = ChatPageKind.UNKNOWN,
                scannedNodeCount = 0, messageListCount = 0, editableInputCount = 0,
                sendActionCount = 0, messageRelatedViewIdCount = 0)
            port.page = GoldenExternalWindowInterference.obscured(profile)
            observeRecovery(runtime)
            port.page = unknown.copy(packageName = "com.immomo.momo", scannedNodeCount = 8, windowGeneration = 6L)
            observeRecovery(runtime)
            port.receivedGreetingsNavigationEvidencePending = true
            port.page = profile
            observeRecovery(runtime) // no independent profile proof yet
            assertNull(manager.snapshot(task))
            assertTrue(flow.isActive)
            assertEquals(lease, tasks.currentLease())
            assertEquals(0, port.messageReads)
            assertEquals(0, port.receivedGreetingsIdleSteps)
            assertTrue(logs.any { it.contains("IDENTITY_NAVIGATION_OBSERVATION_HELD task=$task") })
            assertFalse(runtime.isReceivedGreetingsRecoveryPending())
            assertReplyWritesBlocked(recoveryWriteGate(runtime, tasks, task, PageRuntimeLifecycle.UNCLASSIFIED),
                tasks, UiWriteScope.VERIFIED_GREETING_COMPOSER)
            port.receivedGreetingsIdentityProfileProof = true
            port.page = profile
            requireSilentRecovery(runtime, scheduler, "GREETING_IDENTITY_PROFILE") {
                port.receivedGreetingsIdleSteps > 0
            }
            assertNull(manager.snapshot(task))
            assertTrue(port.receivedGreetingsIdleSteps > 0)
            assertEquals(0, port.messageReads)
            assertEquals(0, port.greetingSendJournalWrites)
            assertTrue(recoveryWriteGate(runtime, tasks, task).permits(UiWriteScope.AUTONOMOUS_GESTURE))

            // A returned list without independently verified original detail is not send permission.
            port.receivedGreetingsIdentityProfileProof = false
            port.page = profile.copy(activityClass = "NewSayHiSessionListActivity", windowGeneration = 7L)
            observeRecovery(runtime)
            assertEquals(lease, tasks.currentLease())
            assertEquals(0, port.messageReads)
            assertEquals(0, port.greetingSendJournalWrites)

            port.greetingIdentityNavigationPending = false
            port.receivedGreetingsNavigationEvidencePending = false
            port.receivedGreetingsIdentityProfileProof = false
            port.page = unknown
            observeRecovery(runtime)
            assertTrue(manager.snapshot(task) != null)
            assertReplyWritesBlocked(recoveryWriteGate(runtime, tasks, task), tasks, UiWriteScope.VERIFIED_GREETING_COMPOSER)
        }

        fun verifyPrivateOcrExternalInterferenceDoesNotReturnOrCount(
            externalInterference: Boolean = false, stopDuringRecovery: Boolean = false,
            unknownContent: Boolean = false, unreadableMixed: Boolean = false,
            asyncReturn: Boolean = false
        ) {
            val scheduler = SharedRuntimeTestScheduler()
            var observing = true
            val recoveredDraftTargets = mutableListOf<String?>()
            var savedReadCheckpoint: PrivateMessagesTraversalCheckpoint? = null
            val readRepository = object : PrivateMessagesTraversalCheckpointRepository {
                override fun load(nowEpochMs: Long) = savedReadCheckpoint
                override fun save(checkpoint: PrivateMessagesTraversalCheckpoint) { savedReadCheckpoint = checkpoint }
                override fun clear() { savedReadCheckpoint = null }
            }
            val candidate = sessionCandidate(completeBoundaryEvidence = true)
            val inbox = ChatPageSnapshot(
                packageName = "com.immomo.momo",
                activityClass = "com.immomo.momo.maintab.MaintabActivity",
                pageKind = ChatPageKind.CHAT_LIST,
                scannedNodeCount = 80,
                editableInputCount = 0,
                messageListCount = 0,
                sendActionCount = 0,
                messageRelatedViewIdCount = 0,
                hasChatTab = true,
                messageListTarget = null,
                inputFieldTarget = null,
                chatListViewport = ScreenRect(0, 120, 720, 1480),
                chatListCandidates = listOf(candidate),
                windowGeneration = 1L
            )
            val port = FakeChatPort().apply {
                sessionRunEnabled = true
                resolvedTapBounds = candidate.rowBounds
                if (unreadableMixed) {
                    detailSearchBatchOverride = { current ->
                        unreadableOcrObservation(requireNotNull(windowSessionKey(current)), messageReads.toLong())
                    }
                    pageAfterBack = inbox
                    deferPrivateReturnReceipt = asyncReturn
                } else if (unknownContent) {
                    detailSearchBatchOverride = { current ->
                        visualPayloadObservation(requireNotNull(windowSessionKey(current)),
                            ChatMessageType.UNKNOWN, messageReads.toLong())
                    }
                } else messageReadStatuses = List(12) { MessageReadStatus.OCR_FAILED }
                page = inbox
            }
            val logs = ArrayList<String>()
            val readDiagnostics = mutableListOf<RunDiagnosticInput>()
            val runtime = AiReplyObservationRuntime(
                scheduler = scheduler,
                sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
                chatPagePort = port,
                chatMessagePort = port,
                chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
                gesturePolicy = object : TestGestureApi {
                    override fun execute(command: GestureIntentRequest, listener: GestureExecutionListener): GestureSubmission {
                        if (command.kind == GestureKind.TAP) port.page = chatDetailSnapshot().let {
                            it.copy(windowGeneration = requireNotNull(it.messageListTarget).window.generation)
                        }
                        listener.onResult(GestureExecutionResult(command.id, GestureExecutionStatus.COMPLETED))
                        return GestureSubmission.ACCEPTED
                    }
                },
                targetPackage = { "com.immomo.momo" },
                privateMessagesCheckpointRepository = if (unreadableMixed) readRepository else null,
                isAiReplyActive = { observing },
                isConversationDraftPending = { recoveredDraftTargets.isNotEmpty() },
                onDraftConversationObserved = { observed, _, _, _ ->
                    if (unknownContent || unreadableMixed)
                        recoveredDraftTargets.add(VisibleDraftContext.replyTarget(observed)?.content)
                    unknownContent
                },
                onLog = logs::add,
                onDiagnosticLog = { input -> logs.add(input.message); readDiagnostics.add(input) },
                inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
                fullInspectionDebounceMs = 300L,
                regionRefreshDebounceMs = 500L
            )
            startPrivateRunFixture(runtime)
            if (unreadableMixed) {
                if (asyncReturn) {
                    runUntil(scheduler, 220) { port.pendingPrivateReturn != null }
                    val deliver = requireNotNull(port.pendingPrivateReturn)
                    assertEquals(0, port.navigateBackCalls)
                    assertEquals(ChatPageKind.CHAT_DETAIL_CANDIDATE, port.page.pageKind)
                    assertTrue(logs.none { it.contains("AI 私聊初次返回证据") })
                    assertTrue(logs.none { it.contains("LIST_RETURN_VERIFIED") })
                    // An admission fact is not terminal; the current owner must wait.
                    deliver(GlobalActionEvidence(ActionDispatchFact.ADMITTED, "TEST_QUEUE_ONLY"))
                    scheduler.drainImmediateTasks()
                    assertEquals(0, port.navigateBackCalls)
                    assertTrue(logs.none { it.contains("AI 私聊初次返回证据") })
                    deliver(GlobalActionEvidence(ActionDispatchFact.COMPLETED, "TEST_GESTURE_TERMINAL"))
                    scheduler.drainImmediateTasks()
                    assertEquals(1, logs.count { it.contains("AI 私聊初次返回证据") })
                    assertTrue(logs.none { it.contains("LIST_RETURN_VERIFIED") })
                    deliver(GlobalActionEvidence(ActionDispatchFact.COMPLETED, "TEST_DUPLICATE"))
                    scheduler.drainImmediateTasks()
                    assertEquals(1, logs.count { it.contains("AI 私聊初次返回证据") })
                    // Destination remains a separate observable fact, never a callback side effect.
                    port.page = inbox
                    assertTrue(recoveredDraftTargets.isEmpty())
                    assertTrue(logs.none { it.contains("AI 发送成功记录") })
                    return
                }
                runUntil(scheduler, 220) { port.navigateBackCalls > 0 }
                assertTrue(logs.any { it.contains("PRIVATE_READ_DEFERRED") && it.contains("OCR_TEXT_CONFLICT") })
                assertTrue(readDiagnostics.any { it.eventType == "AI_MESSAGE_READ_BLOCKED" &&
                    it.reason == "OCR_VISUAL_CONTENT_UNRESOLVED" })
                assertTrue(requireNotNull(savedReadCheckpoint).unfinishedSessions.any {
                    it.disposition == com.freedom.features.aireply.ports.UnfinishedPrivateSessionDisposition.SEND_DEFERRED_THIS_ROUND &&
                        it.replyRequestKey == null
                })
                assertTrue(recoveredDraftTargets.isEmpty())
                assertTrue(logs.none { it.contains("AI 发送成功记录") })
                return
            }
            if (externalInterference) {
                runUntil(scheduler, 180) { scheduler.hasPendingDelay(700L) &&
                    logs.any { it.contains("AI 消息复读：") } }
                val original = port.page
                val trigger = readDiagnostics.first { it.eventType == "AI_MESSAGE_READ_BLOCKED" }
                assertEquals(PrivateMessagesTaskController.TASK_ID, trigger.taskId)
                assertEquals(original.messageListTarget?.window?.windowId, trigger.windowId)
                assertEquals("FAULT_AT_TRIGGER", trigger.inputOriginEvidence)
                val readsBeforePopup = port.messageReads
                val retiredRetry = scheduler.pendingCallback(700L)
                port.page = GoldenExternalWindowInterference.obscured(original)
                scheduler.runNextWithDelay(700L)
                assertEquals(readsBeforePopup, port.messageReads)
                assertEquals(0, port.navigateBackCalls)
                assertEquals(0, port.persistedChatSamples)
                // Window restoration is only a change of platform evidence. A target
                // event is never delivered; the existing owner must schedule the read.
                port.page = original
                if (stopDuringRecovery) {
                    assertTrue(runtime.requestPageRouteObservation())
                    val pendingBeforeStop = scheduler.pendingCallbacks()
                    observing = false
                    runtime.reset("user stopped during external-window recovery", preservePendingRecovery = false)
                    // Also deliver retired callbacks to model a callback already dequeued
                    // by Handler when cancellation occurred.
                    retiredRetry()
                    pendingBeforeStop.forEach { it() }
                    assertEquals(readsBeforePopup, port.messageReads)
                    assertEquals(0, port.navigateBackCalls)
                    assertEquals(0, port.persistedChatSamples)
                    assertFalse(runtime.requestPageRouteObservation())
                    assertTrue(readDiagnostics.none { it.eventType == "AI_MESSAGE_READ_ADMITTED" })
                    return
                }
                val resumedLogStart = logs.size
                requireSilentRecovery(runtime, scheduler, "PRIVATE_OCR_RETRY") {
                    port.messageReads > readsBeforePopup
                }
                assertEquals(original.messageListTarget?.window, port.lastMessagePage?.messageListTarget?.window)
                assertEquals(0, port.navigateBackCalls)
                // The invalidated retry itself can already have emitted a generic
                // READ_ONLY_RECHECK_SCHEDULED event. It is not proof that the resumed
                // OCR read exhausted its fast retries and scheduled its own successor.
                fun freshOcrRecheck(): String? = logs.drop(resumedLogStart).firstOrNull {
                    it.contains("READ_ONLY_RECHECK_SCHEDULED") &&
                        it.contains("reason=OCR_READ_NOT_CONFIRMED")
                }
                GoldenExternalWindowInterference.requireProgressAfterReady(
                    "PRIVATE_OCR_RETRY_EXHAUSTED_AFTER_POPUP",
                    scheduler::shortestPendingDelay, scheduler::runNextShortestDelay
                ) { freshOcrRecheck() != null }
                assertTrue(logs.drop(resumedLogStart).any { it.contains("OCR_READ_NOT_CONFIRMED") })
                assertEquals(0, port.persistedChatSamples)
                assertEquals(0, port.navigateBackCalls)
                val recheck = requireNotNull(freshOcrRecheck())
                val attempt = requireNotNull(Regex("attempt=(\\d+)").find(recheck)).groupValues[1].toInt()
                val reportedDelay = requireNotNull(Regex("delayMs=(\\d+)").find(recheck)).groupValues[1].toLong()
                // The popup can have advanced the existing retry stage. Verify the
                // actual stage's unchanged cadence, not the clean-run first delay.
                val expectedDelay = com.freedom.features.recovery.RecoveryScheduler.readOnlyRetryDelayMs(attempt)
                assertEquals(expectedDelay, reportedDelay)
                assertTrue(expectedDelay in 500L..30_000L)
                assertTrue("Resumed OCR has no pending recheck for delay=$expectedDelay",
                    scheduler.hasPendingDelay(expectedDelay))
                val readsBeforeRecheck = port.messageReads
                scheduler.runNextWithDelay(expectedDelay)
                GoldenExternalWindowInterference.requireProgressAfterReady(
                    "PRIVATE_OCR_RECHECK_CALLBACK_AFTER_POPUP",
                    scheduler::shortestPendingDelay, scheduler::runNextShortestDelay
                ) { port.messageReads > readsBeforeRecheck }
                assertEquals(original.messageListTarget?.window, port.lastMessagePage?.messageListTarget?.window)
                assertEquals(0, port.navigateBackCalls)
                assertEquals(0, port.persistedChatSamples)
                assertTrue(logs.none { it.contains("AI 发送成功记录") })
                return
            }
            runUntil(scheduler, 180) { logs.any { it.contains("READ_ONLY_RECHECK_SCHEDULED") } }
            val trigger = readDiagnostics.first { it.eventType == "AI_MESSAGE_READ_BLOCKED" }
            assertEquals(PrivateMessagesTaskController.TASK_ID, trigger.taskId)
            assertEquals(port.page.messageListTarget?.window?.windowId, trigger.windowId)
            assertEquals("READ_BLOCKED", trigger.result)
            if (unknownContent) {
                assertEquals("LATEST_VISUAL_CONTENT_OR_DIRECTION_UNCONFIRMED",
                    logs.firstOrNull { it.contains("AI_MESSAGE_ADMISSION_EVIDENCE") &&
                        it.contains("LATEST_VISUAL_CONTENT_OR_DIRECTION_UNCONFIRMED") }
                        ?.let { "LATEST_VISUAL_CONTENT_OR_DIRECTION_UNCONFIRMED" })
                assertTrue(logs.none { it.contains("PRIVATE_READ_DEFERRED：") })
            }
            assertTrue(readDiagnostics.none { it.eventType == "AI_MESSAGE_READ_ADMITTED" })
            assertEquals(0, port.navigateBackCalls)
            assertEquals(0, port.persistedChatSamples)
            assertTrue(logs.any { it.contains("OCR_READ_NOT_CONFIRMED") })
            assertTrue(scheduler.hasPendingDelay(500L))
            val earlierReads = port.messageReads
            runUntil(scheduler, 160) { port.messageReads > earlierReads }
            assertTrue(port.messageReads > earlierReads)
            assertEquals(0, port.navigateBackCalls)
            assertTrue(logs.none { it.contains("AI 发送成功记录") })
            if (unknownContent) {
                assertTrue(recoveredDraftTargets.isEmpty())
                val originalWindow = requireNotNull(windowSessionKey(port.page))
                port.persistChatSampleResult = 0
                // Recovery is a real new scheduler-owned read. No sample or draft is
                // admitted merely because the failed read was repeated.
                port.detailSearchBatchOverride = { current ->
                    positiveTextBatch(requireNotNull(windowSessionKey(current)), ChatMessageRowKind.NON_MESSAGE)
                        .copy(capturedAtMillis = 1_000L + port.messageReads,
                            observationBatchId = "restored-private-${port.messageReads}")
                }
                runUntil(scheduler, 180) { recoveredDraftTargets.isNotEmpty() && port.persistedChatSamples > 0 }
                assertEquals("你好", recoveredDraftTargets.first())
                assertEquals(originalWindow, windowSessionKey(port.page))
                assertEquals(0, port.navigateBackCalls)
                assertTrue(logs.any { it.contains("CHAT_SAMPLE_CALL_NO_INDEX") })
                assertFalse(logs.any { it.contains("CHAT_SAMPLE_CALL_FAILED") })
                val noIndex = logs.last { it.contains("CHAT_SAMPLE_CALL_NO_INDEX") }
                val noIndexEvent = com.freedom.core.logging.RunLogBudgetPolicy.toEvent(
                    noIndex, "synthetic-run", 3L, 3L, 3L)
                assertEquals(com.freedom.core.logging.RunLogLevel.INFO, noIndexEvent.level)
                assertNull(com.freedom.core.logging.RunIncidentEvidencePolicy.triggerLevel(noIndexEvent))

                // A distinct actual archive-call exception must still be observable.
                // Deliver fresh evidence through the existing runtime handler; the
                // retained draft prevents return while archive evidence is incomplete.
                port.throwOnPersistChatSample = true
                val attempts = port.persistedChatSamples
                handleGreetingTestBatch(runtime,
                    positiveTextBatch(originalWindow, ChatMessageRowKind.NON_MESSAGE)
                        .copy(capturedAtMillis = 10_000L, observationBatchId = "archive-exception-read"),
                    port.page)
                assertEquals(attempts + 1, port.persistedChatSamples)
                val actualFailure = logs.last { it.contains("CHAT_SAMPLE_CALL_FAILED") }
                val failureEvent = com.freedom.core.logging.RunLogBudgetPolicy.toEvent(
                    actualFailure, "synthetic-run", 4L, 4L, 4L)
                assertEquals(com.freedom.core.logging.RunLogLevel.ERROR, failureEvent.level)
                assertEquals(com.freedom.core.logging.RunLogLevel.ERROR,
                    com.freedom.core.logging.RunIncidentEvidencePolicy.triggerLevel(failureEvent))
                assertEquals(0, port.navigateBackCalls)
                assertTrue(logs.none { it.contains("AI 发送成功记录") })
            }
        }

        private data class PreScrollPageRecoveryFixture(
            val scheduler: SharedRuntimeTestScheduler,
            val runtime: AiReplyObservationRuntime,
            val port: FakeChatPort,
            val listPage: ChatPageSnapshot,
            val logs: MutableList<String>,
            val ownership: TaskCoordinator,
            val checkpoint: () -> PrivateMessagesTraversalCheckpoint?,
            val dispatchedGestures: () -> Int
        )

        private fun preScrollPageRecoveryFixture(
            sendControlRecoveryPending: () -> Boolean = { false },
            greetingCheckpointRepository: MomoSayHiTraversalCheckpointRepository? = null,
            checkpointSaveAllowed: () -> Boolean = { true },
            foregroundQuietRemainingMs: () -> Long = { 0L }
        ): PreScrollPageRecoveryFixture {
            val scheduler = SharedRuntimeTestScheduler()
            val listPage = ChatPageSnapshot(
                packageName = "com.immomo.momo",
                activityClass = "com.immomo.momo.maintab.MaintabActivity",
                pageKind = ChatPageKind.CHAT_LIST,
                scannedNodeCount = 80,
                editableInputCount = 0,
                messageListCount = 0,
                sendActionCount = 0,
                messageRelatedViewIdCount = 0,
                hasChatTab = true,
                messageListTarget = null,
                inputFieldTarget = null,
                chatListViewport = ScreenRect(0, 120, 720, 1480),
                chatListCandidates = listOf(sessionCandidate(
                    completeBoundaryEvidence = true, unreadStatus = ChatUnreadStatus.READ
                )),
                windowGeneration = 1L
            )
            val port = FakeChatPort().apply {
                sessionRunEnabled = true
                page = listPage
            }
            var saved: PrivateMessagesTraversalCheckpoint? = null
            val repository = object : PrivateMessagesTraversalCheckpointRepository {
                override fun load(nowEpochMs: Long): PrivateMessagesTraversalCheckpoint? = saved
                override fun save(checkpoint: PrivateMessagesTraversalCheckpoint) {
                    check(checkpointSaveAllowed()) { "injected checkpoint save failure" }
                    saved = checkpoint
                }
                override fun clear() = Unit
            }
            val logs = mutableListOf<String>()
            val ownership = TaskCoordinator(UiOperationOwnershipCoordinator())
            var gestures = 0
            val runtime = AiReplyObservationRuntime(
                scheduler = scheduler,
                sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
                chatPagePort = port,
                chatMessagePort = port,
                chatSessionManagementPort = port,
                gesturePolicy = object : TestGestureApi {
                    override fun execute(
                        command: GestureIntentRequest, callback: GestureExecutionListener
                    ): GestureSubmission {
                        gestures++
                        return GestureSubmission.ACCEPTED
                    }
                },
                targetPackage = { "com.immomo.momo" },
                isAiReplyActive = { true },
                onLog = logs::add,
                inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
                fullInspectionDebounceMs = 300L,
                regionRefreshDebounceMs = 500L,
                taskCoordinator = ownership,
                currentRunGeneration = { 6L },
                privateMessagesCheckpointRepository = repository,
                receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, greetingCheckpointRepository),
                isSendControlRecoveryPending = sendControlRecoveryPending,
                foregroundQuietRemainingMs = foregroundQuietRemainingMs
            )
            startPrivateRunFixture(runtime)
            assertEquals("AI_REPLY_PRIVATE_MESSAGES", ownership.activeTaskId())
            return PreScrollPageRecoveryFixture(
                scheduler, runtime, port, listPage, logs, ownership, { saved }, { gestures }
            )
        }

        private fun awaitPreScrollRecovery(fixture: PreScrollPageRecoveryFixture) {
            var steps = 0
            while (fixture.logs.none { it.contains("RECOVERY_EXECUTION_READY") } &&
                steps < 80 && fixture.scheduler.pendingCount() > 0
            ) {
                // A 0ms page read must run before the recurring 500ms+ recovery timer.
                fixture.scheduler.runNextShortestDelay()
                steps++
            }
            assertTrue(
                "Recovery not reached after $steps steps; pending=${fixture.scheduler.pendingCount()}; " +
                    "recentLogs=${fixture.logs.takeLast(45)}",
                fixture.logs.any { it.contains("RECOVERY_EXECUTION_READY") }
            )
        }

        private fun pairedOwner(fixture: PreScrollPageRecoveryFixture): AiReplyTaskOwnership =
            fixture.runtime.javaClass.getDeclaredField("taskOwnership").apply { isAccessible = true }
                .get(fixture.runtime) as AiReplyTaskOwnership

        private fun privateQuotaBoundary(fixture: PreScrollPageRecoveryFixture): Boolean =
            fixture.runtime.javaClass.getDeclaredMethod("handlePrivateQuotaBoundary", ChatPageSnapshot::class.java)
                .apply { isAccessible = true }.invoke(fixture.runtime, fixture.listPage) as Boolean

        private fun pageObservationOwner(runtime: AiReplyObservationRuntime): MomoPageObservationCoordinator {
            val field = runtime.javaClass.getDeclaredField("pageObservationCoordinator\$delegate")
                .apply { isAccessible = true }
            return (field.get(runtime) as Lazy<*>).value as MomoPageObservationCoordinator
        }

        private fun cancelFixtureStartupObservation(fixture: PreScrollPageRecoveryFixture) {
            val owner = pageObservationOwner(fixture.runtime)
            owner.cancelExplicitInspectionHandle()
            owner.clearExplicitInspectionHandle()
        }

        private data class CapturedScrollRecoveryFixture(
            val scheduler: SharedRuntimeTestScheduler,
            val runtime: AiReplyObservationRuntime,
            val logs: MutableList<String>,
            val request: GestureIntentRequest,
            val listener: GestureExecutionListener,
            val savedCheckpoint: () -> PrivateMessagesTraversalCheckpoint?,
            val dispatchedGestures: () -> Int,
            val cancelledRequests: List<String>,
            val latestRequest: () -> GestureIntentRequest?,
            val latestListener: () -> GestureExecutionListener?,
            val port: FakeChatPort,
            val recoveryManager: UnifiedRecoveryTransactionManager?
        )

        private fun capturedScrollRecoveryFixture(observedDetail: Boolean = false): CapturedScrollRecoveryFixture {
            val scheduler = SharedRuntimeTestScheduler()
            val viewport = ScreenRect(0, 120, 720, 1480)
            val port = FakeChatPort().apply {
                sessionRunEnabled = true
                observedDetailIdentityEnabled = observedDetail
                page = ChatPageSnapshot(
                    packageName = "com.immomo.momo",
                    activityClass = "com.immomo.momo.maintab.MaintabActivity",
                    pageKind = ChatPageKind.CHAT_LIST,
                    scannedNodeCount = 80,
                    editableInputCount = 0,
                    messageListCount = 0,
                    sendActionCount = 0,
                    messageRelatedViewIdCount = 0,
                    hasChatTab = true,
                    messageListTarget = null,
                    inputFieldTarget = null,
                    chatListViewport = viewport,
                    chatListCandidates = listOf(sessionCandidate(unreadStatus = ChatUnreadStatus.READ))
                )
            }
            val logs = mutableListOf<String>()
            val recoveryManager = if (observedDetail) UnifiedRecoveryTransactionManager({ 6L }, logs::add) else null
            var request: GestureIntentRequest? = null
            var listener: GestureExecutionListener? = null
            var dispatchCount = 0
            val cancelledRequests = mutableListOf<String>()
            var saved: PrivateMessagesTraversalCheckpoint? = null
            val repo = object : PrivateMessagesTraversalCheckpointRepository {
                override fun load(nowEpochMs: Long): PrivateMessagesTraversalCheckpoint? = saved
                override fun save(checkpoint: PrivateMessagesTraversalCheckpoint) { saved = checkpoint }
                override fun clear() = Unit
            }
            val runtime = AiReplyObservationRuntime(
                scheduler = scheduler,
                sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
                chatPagePort = port,
                chatMessagePort = port,
                chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
                gesturePolicy = object : TestGestureApi {
                    override fun cancelActive(commandId: String, reason: String): Boolean {
                        cancelledRequests += commandId
                        return true
                    }

                    override fun execute(
                        command: GestureIntentRequest,
                        callback: GestureExecutionListener
                    ): GestureSubmission {
                        dispatchCount++
                        request = command
                        listener = callback
                        return GestureSubmission.ACCEPTED
                    }
                },
                targetPackage = { "com.immomo.momo" },
                isAiReplyActive = { true },
                onLog = logs::add,
                inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
                fullInspectionDebounceMs = 300L,
                regionRefreshDebounceMs = 500L,
                taskCoordinator = TaskCoordinator(UiOperationOwnershipCoordinator()),
                currentRunGeneration = { 6L },
                privateMessagesCheckpointRepository = repo,
                recoveryTransactionManager = recoveryManager
            )
            startPrivateRunFixture(runtime)
            runUntil(scheduler, 60) { request?.intent is GestureIntent.VerticalSwipe && listener != null }
            return CapturedScrollRecoveryFixture(
                scheduler, runtime, logs, requireNotNull(request), requireNotNull(listener),
                { saved }, { dispatchCount }, cancelledRequests, { request }, { listener }, port, recoveryManager
            )
        }

        private fun runUntilShortestDelay(scheduler: SharedRuntimeTestScheduler, maxSteps: Int, condition: () -> Boolean) {
            var steps = 0
            while (!condition() && steps < maxSteps && scheduler.pendingCount() > 0) {
                scheduler.runNextShortestDelay()
                steps++
            }
            assertTrue("Condition not reached after $steps delay-ordered scheduler steps", condition())
        }

        private fun event(
            type: AccessibilityEventType,
            vararg signals: AccessibilityUiSignal
        ) = AccessibilityEventEnvelope(
            type = type,
            packageName = "com.immomo.momo",
            className = "",
            contentChanges = if (type == AccessibilityEventType.WINDOW_CONTENT_CHANGED) {
                setOf(AccessibilityContentChange.SUBTREE)
            } else emptySet(),
            eventTimeMillis = 1L,
            eventText = emptyList(),
            contentDescription = null,
            source = null,
            signals = signals.toSet()
        )

        fun l10cTwoCompleteSlicesCanAlternateAgainWithoutReplayingOldReceipts() {
            val fixture = preScrollPageRecoveryFixture()
            cancelFixtureStartupObservation(fixture)
            val port = fixture.port
            port.receivedGreetingsWorkflowEnabled = true
            port.provideMessageTabPositionEvidence = true
            port.receivedGreetingsTraversalStatusValue = ReceivedGreetingsTraversalStatus.SCANNING
            port.pageAfterReceivedGreetingsReturn = fixture.listPage
            val owner = pairedOwner(fixture)
            val executor = fixture.runtime.javaClass.getDeclaredField("privateMessagesTraversalTaskExecutor")
                .apply { isAccessible = true }.get(fixture.runtime) as PrivateMessagesTraversalTaskExecutor
            executor.lockedUnreadSessionKeys += "retained-offscreen"
            executor.prepareConfirmedSendReturnCheckpoint(runGeneration = executor.checkpointRunGeneration, sendConfirmationId = executor.checkpointLastSuccessfulTaskId, observedVisit = false, currentSessionKey = "retained-offscreen")
            fun credit(receipt: String, participant: String): Boolean {
                owner.retainPrivateQuotaReceipt(receipt, participant)
                owner.markPrivateQuotaReturnReady(receipt)
                return privateQuotaBoundary(fixture)
            }
            assertFalse(credit("private-a", "a"))
            assertTrue(credit("private-b", "b"))
            assertEquals("AI_REPLY_RECEIVED_GREETINGS", fixture.ownership.activeTaskId())
            port.page = fixture.listPage.copy(
                activityClass = "com.immomo.momo.newsayhi.NewSayHiListActivity",
                pageKind = ChatPageKind.NON_CHAT, hasChatTab = false, chatListCandidates = emptyList()
            )
            // 150454-430: one confirmed greeting, then a visual-only visit with no
            // receipt, then the second successful reply. Neither observation nor a
            // duplicate receipt can use the remaining user quota.
            port.greetingVerifiedReturnReceipts = listOf("greeting-a")
            runUntil(fixture.scheduler, 40) { owner.greetingSliceCompleted >= 1 }
            assertTrue(fixture.logs.any { it.contains("PAIRED_QUOTA[COUNT] task=GREETINGS;completed=1/2") })
            assertEquals(1, owner.greetingSliceCompleted)
            assertEquals("AI_REPLY_RECEIVED_GREETINGS", fixture.ownership.activeTaskId())
            assertEquals(0, port.receivedGreetingsPriorityReturns)
            val idleStepsBefore = port.receivedGreetingsIdleSteps
            runUntilShortestDelay(fixture.scheduler, 40) { port.receivedGreetingsIdleSteps > idleStepsBefore }
            assertEquals(1, owner.greetingSliceCompleted)
            assertEquals(0, port.receivedGreetingsPriorityReturns)
            port.greetingVerifiedReturnReceipts = listOf("greeting-a", "greeting-b")
            runUntil(fixture.scheduler, 40) { fixture.ownership.activeTaskId() == "AI_REPLY_PRIVATE_MESSAGES" }
            assertTrue(fixture.logs.any { it.contains("跨任务交接[PRIVATE_LEASE_TRANSFERRED]") })
            assertEquals("AI_REPLY_PRIVATE_MESSAGES", fixture.ownership.activeTaskId())
            assertEquals(0, owner.greetingSliceCompleted)
            assertEquals(0, owner.privateSliceCompleted)
            assertEquals(setOf("retained-offscreen"), executor.lockedUnreadSessionKeys)
            assertEquals("retained-offscreen", executor.checkpointNextCursorKey)
            // PP distinguishes a verified normal handoff from exceptional recovery.
            // The ordinary continuation must prove fresh cursor/inbox evidence without
            // inventing a RECOVERY_EXECUTION_READY event or a new task lease.
            runUntilShortestDelay(fixture.scheduler, 80) {
                fixture.logs.any { it.contains("跨任务循环[CURSOR_RESUME]") } &&
                    fixture.logs.any { it.contains("启动准入[UNREAD_BOUNDARY_CONFIRMED]") }
            }
            assertFalse(fixture.logs.any { it.contains("RECOVERY_EXECUTION_READY") })
            assertEquals("AI_REPLY_PRIVATE_MESSAGES", fixture.ownership.activeTaskId())
            assertFalse(credit("private-a", "a"))
            assertEquals(0, owner.privateSliceCompleted)
            assertFalse(credit("private-c", "c"))
            assertTrue(credit("private-d", "d"))
            assertEquals("AI_REPLY_RECEIVED_GREETINGS", fixture.ownership.activeTaskId())
            assertEquals(2, port.receivedGreetingsNavigationTaskStarts)
            val quotaTrace = fixture.logs.filter { it.contains("PAIRED_QUOTA[COUNT]") || it.contains("PAIRED_QUOTA[SLICE_TRANSFERRED]") }
            assertEquals(listOf(
                "PAIRED_QUOTA[COUNT] task=PRIVATE;completed=1/2",
                "PAIRED_QUOTA[COUNT] task=PRIVATE;completed=2/2",
                "PAIRED_QUOTA[SLICE_TRANSFERRED] task=PRIVATE;completed=2/2;reason=SAFE_SESSION_BOUNDARY",
                "PAIRED_QUOTA[COUNT] task=GREETINGS;completed=1/2",
                "PAIRED_QUOTA[COUNT] task=GREETINGS;completed=2/2",
                "PAIRED_QUOTA[SLICE_TRANSFERRED] task=GREETINGS;completed=2/2",
                "PAIRED_QUOTA[COUNT] task=PRIVATE;completed=1/2",
                "PAIRED_QUOTA[COUNT] task=PRIVATE;completed=2/2",
                "PAIRED_QUOTA[SLICE_TRANSFERRED] task=PRIVATE;completed=2/2;reason=SAFE_SESSION_BOUNDARY"
            ), quotaTrace)
            assertEquals(1, port.receivedGreetingsConfirmedReturns)
            assertTrue(port.lastGreetingsReturnPreservedTraversal)
            fixture.runtime.reset("test stop")
        }

        fun m01e2RecoveredCardOnlyDetailSearchesBeforeIdentityAndNeverAdmitsBusiness(cardBatch: (String) -> ChatMessageBatch, listBounds: ScreenRect, composerMissing: Boolean = false) {
            val fixture = capturedScrollRecoveryFixture(observedDetail = true)
            fixture.listener.onResult(GestureExecutionResult(fixture.request.id, GestureExecutionStatus.CANCELLED))
            runUntilShortestDelay(fixture.scheduler, 40) {
                fixture.logs.any { it.contains("PAUSED_CHECKPOINT_SAVED") && it.contains("GESTURE_SCROLL_CANCELLED") }
            }
            fixture.port.detailSearchViewport = listBounds
            fixture.port.detailSearchBatchOverride = { snapshot ->
                val window = requireNotNull(snapshot.messageListTarget).window
                val key = "${window.packageName}|${window.windowId}|${window.generation}|conversation=${snapshot.conversationIdentityKey()}"
                cardBatch(key)
            }
            fixture.port.page = chatDetailSnapshot().let {
                if (composerMissing) it.copy(inputFieldTarget = null, editableInputCount = 0, sendActionCount = 0) else it
            }
            fixture.runtime.schedule(event(AccessibilityEventType.WINDOW_STATE_CHANGED))
            runUntilShortestDelay(fixture.scheduler, 80) {
                fixture.latestRequest()?.id?.startsWith("private-detail-search-") == true
            }
            val search = requireNotNull(fixture.latestRequest())
            val searchWindow = requireNotNull(fixture.port.page.messageListTarget).window
            assertTrue(fixture.runtime.confirmsPrivateDetailSearchCommand(search.id, searchWindow))
            assertFalse(fixture.runtime.confirmsPrivateDetailSearchCommand("private-detail-search-forged", searchWindow))
            assertFalse(fixture.runtime.confirmsPrivateDetailSearchCommand(search.id,
                searchWindow.copy(generation = searchWindow.generation + 1)))
            assertEquals(2, fixture.dispatchedGestures())
            assertEquals(VerticalSwipeDirection.DOWN, (search.intent as GestureIntent.VerticalSwipe).direction)
            assertNull(fixture.port.observedDetailTarget)
            assertEquals(0, fixture.port.identityCaptureRequests)
            assertEquals(0, fixture.port.ocrAsyncReadRequests)
            assertEquals(0, fixture.port.persistedChatSamples)
            val original = requireNotNull(fixture.savedCheckpoint())
            fixture.port.detailSearchBatchOverride = null
            requireNotNull(fixture.latestListener()).onResult(
                GestureExecutionResult(search.id, GestureExecutionStatus.COMPLETED)
            )
            runUntilShortestDelay(fixture.scheduler, 80) { fixture.port.observedDetailTarget != null }
            assertEquals(original, fixture.savedCheckpoint())
            if (composerMissing) {
                val captured = requireNotNull(fixture.port.observedDetailTarget)
                assertNull(captured.snapshot.inputFieldTarget)
                assertEquals(searchWindow, captured.sourceWindow())
            }
            assertEquals(2, fixture.dispatchedGestures())
            assertEquals(0, fixture.port.ocrAsyncReadRequests)
            assertEquals(0, fixture.port.persistedChatSamples)
            assertFalse(fixture.logs.any { it.contains("OBSERVED_PRIVATE_BUSINESS_ADMITTED") })
            assertFalse(fixture.runtime.confirmsPrivateDetailSearchCommand(search.id, searchWindow))
            fixture.runtime.reset("test stop")
        }

    private interface TestGestureApi : GestureApi {
        override fun cancelActive(commandId: String, reason: String): Boolean = false

        override fun captureContext(
            expectedWindow: WindowRef?,
            expectedCoordinates: GestureCoordinateContext?
        ): GestureExecutionContext =
            GestureExecutionContext(
                runGeneration = 0L,
                targetWindow = expectedWindow ?: WindowRef("com.immomo.momo", "MainActivity", 0L, 1),
                coordinateContext = expectedCoordinates ?: GestureCoordinateContext(
                    displayId = 0,
                    widthPixels = 1080,
                    heightPixels = 1920,
                    density = 3f,
                    rotationDegrees = 0
                )
            )
    }

    private fun testAndroidRecoveryReadiness(page: ChatPageSnapshot): TargetAppReadinessSnapshot {
        val window = page.inputFieldTarget?.window ?: page.messageListTarget?.window
            ?: page.sessionListNavigationTarget?.nodeTarget?.window
            ?: page.chatListCandidates.firstOrNull()?.rowTarget?.window
        return TargetAppReadinessSnapshot(
            status = TargetAppReadinessStatus.READY,
            targetPackage = "com.immomo.momo",
            foregroundPackage = "com.immomo.momo",
            activityClass = page.activityClass.ifBlank { window?.activityClass.orEmpty() },
            runMode = RunMode.AI_REPLY,
            windowId = window?.windowId ?: 116,
            pageGeneration = window?.generation ?: page.windowGeneration
        )
    }

        private fun sessionCandidate(
            rowIndex: Int = 0,
            nameText: String = "Sample Contact",
            unreadStatus: com.freedom.features.aireply.ports.ChatUnreadStatus =
                com.freedom.features.aireply.ports.ChatUnreadStatus.UNREAD,
            completeBoundaryEvidence: Boolean = false,
            windowGeneration: Long = 1L,
            previewBoundsValid: Boolean = true
        ) = ChatListCandidateSnapshot(
            rowIndex = rowIndex,
            rowTarget = NodeTarget(
                WindowRef("com.immomo.momo", "com.immomo.momo.maintab.MaintabActivity", windowGeneration, 1),
                NodePath(listOf(0, rowIndex)),
                expectedClassName = "android.widget.RelativeLayout"
            ),
            rowBounds = ScreenRect(0, 200 + rowIndex * 150, 720, 350 + rowIndex * 150),
            rowVisibleToUser = completeBoundaryEvidence,
            intersectsViewport = true,
            fullyInsideViewport = true,
            rowBoundsValid = true,
            avatarBounds = ScreenRect(20, 220 + rowIndex * 150, 110, 310 + rowIndex * 150),
            avatarPath = NodePath(listOf(0, rowIndex, 0)),
            nameText = nameText,
            nameSource = com.freedom.features.aireply.ports.ChatNodeTextSource.NODE_TEXT,
            nameNodePath = NodePath(listOf(0, rowIndex, 1, 0)),
            nameBounds = ScreenRect(150, 215 + rowIndex * 150, 380, 250 + rowIndex * 150),
            nameNodeVisibleToUser = completeBoundaryEvidence,
            nameBoundsIntersectViewport = true,
            nameBoundsFullyInsideViewport = true,
            nameBoundsValid = true,
            previewText = "Preview",
            previewSource = com.freedom.features.aireply.ports.ChatNodeTextSource.NODE_TEXT,
            previewNodePath = null,
            previewBounds = ScreenRect(150, 255 + rowIndex * 150, 620, 290 + rowIndex * 150),
            previewNodeVisibleToUser = completeBoundaryEvidence,
            previewBoundsIntersectViewport = true,
            previewBoundsFullyInsideViewport = true,
            previewBoundsValid = previewBoundsValid,
            unreadStatus = unreadStatus,
            timestampText = "10:20",
            timestampSource = com.freedom.features.aireply.ports.ChatNodeTextSource.NODE_TEXT,
            timestampNodePath = null,
            timestampBounds = null,
            timestampNodeVisibleToUser = false
        )

        private fun chatDetailSnapshot(windowGeneration: Long = 1L) = ChatPageSnapshot(
            packageName = "com.immomo.momo",
            activityClass = "ChatActivity",
            pageKind = ChatPageKind.CHAT_DETAIL_CANDIDATE,
            scannedNodeCount = 40,
            editableInputCount = 1,
            messageListCount = 1,
            sendActionCount = 1,
            messageRelatedViewIdCount = 1,
            hasChatTab = false,
            messageListTarget = NodeTarget(WindowRef("com.immomo.momo", "ChatActivity", windowGeneration, 1), NodePath(listOf(1, 2))),
            inputFieldTarget = NodeTarget(WindowRef("com.immomo.momo", "ChatActivity", windowGeneration, 1), NodePath(listOf(1, 3))),
            // Production accepts message reads only when the chat partner identity is verified.
            chatTitleText = "与Sample Contact对话"
        )

        private fun runUntil(scheduler: SharedRuntimeTestScheduler, maxSteps: Int, condition: () -> Boolean) {
            var steps = 0
            while (!condition() && steps < maxSteps && scheduler.pendingCount() > 0) {
                scheduler.runNext()
                steps++
            }
            assertTrue("Condition not reached after $steps scheduler steps", condition())
        }

        private fun greetingDraftTestPort(): FakeChatPort {
            val identity = ContactRowIdentity(
                snapshotId = "greeting-profile-proof", temporaryUserId = "greeting-row",
                contactId = "verified-platform-contact", confidence = ContactIdentityConfidence.PLATFORM_ID_VERIFIED
            )
            return FakeChatPort().apply {
                sessionRunEnabled = true
                receivedGreetingsWorkflowEnabled = true
                receivedGreetingsTraversalStatusValue = ReceivedGreetingsTraversalStatus.DETAIL_READY
                receivedGreetingsContactIdentity = identity
                receivedGreetingsRowKeyHash = "hashed-original-row"
                receivedGreetingsDisplayName = "Sample Contact"
                simulateStructureThenOcr = true
                ocrDebugTextByRowIndex = mapOf(1 to "hello greeting")
                page = chatDetailSnapshot()
            }
        }

        private fun greetingRuntimeFixture(
            scheduler: SharedRuntimeTestScheduler,
            port: FakeChatPort,
            logs: MutableList<String>,
            greetingDraft: (ChatMessageBatch) -> Boolean,
            sendConfirmation: () -> com.freedom.features.aireply.shared.reply.SendConfirmationResult = {
                com.freedom.features.aireply.shared.reply.SendConfirmationResult.NOT_PENDING
            },
            consumeSendId: () -> String? = { null },
            sendConfirmationPending: () -> Boolean = { false },
            preSendModelFailureVerifier: (
                com.freedom.features.aireply.shared.reply.AiReplyPreSendModelFailure, ChatPageSnapshot
            ) -> Boolean = { _, _ -> false },
            modelFailureDeferred: (com.freedom.features.aireply.shared.reply.AiReplyPreSendModelFailure) -> Unit = {},
            readDiagnostics: MutableList<RunDiagnosticInput>? = null
        ): AiReplyObservationRuntime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(
                port, null,
                onGreetingDraftConversationObserved = { batch, _, _, _, _ -> greetingDraft(batch) },
                verifyGreetingPreSendModelFailure = preSendModelFailureVerifier,
                onGreetingModelFailureDeferred = modelFailureDeferred,
                onRecoveredGreetingSendTransaction = { _, _, _ ->
                    val result = sendConfirmation()
                    com.freedom.features.aireply.shared.reply.ReplySendTransactionOutcome(
                        status = result,
                        finalSendConfirmationId = if (result == com.freedom.features.aireply.shared.reply.SendConfirmationResult.CONFIRMED) {
                            consumeSendId()
                        } else null
                    )
                }
            ),
            gesturePolicy = NoOpGestureApi,
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = logs::add,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L,
            onSendTransaction = { _, _ ->
                val result = sendConfirmation()
                com.freedom.features.aireply.shared.reply.ReplySendTransactionOutcome(
                    status = result,
                    finalSendConfirmationId = if (result == com.freedom.features.aireply.shared.reply.SendConfirmationResult.CONFIRMED) {
                        consumeSendId()
                    } else null
                )
            },
            isSendConfirmationPending = sendConfirmationPending,
            onDiagnosticLog = { input -> logs.add(input.message); readDiagnostics?.add(input) }
        )

        private fun activateGreetingTestFlow(runtime: AiReplyObservationRuntime): ReceivedGreetingsTaskFlowController {
            AiReplyObservationRuntime::class.java.getDeclaredField("sessionRunStarted").apply {
                isAccessible = true
            }.setBoolean(runtime, true)
            val flow = AiReplyObservationRuntime::class.java.getDeclaredField("receivedGreetingsTaskFlow").apply {
                isAccessible = true
            }.get(runtime) as ReceivedGreetingsTaskFlowController
            assertTrue(flow.claimOwnership("greeting test active"))
            flow.markStarted()
            return flow
        }

        private fun readGreetingTestMessages(runtime: AiReplyObservationRuntime, snapshot: ChatPageSnapshot) {
            AiReplyObservationRuntime::class.java.getDeclaredMethod(
                "readVisibleMessages", ChatPageSnapshot::class.java
            ).apply { isAccessible = true }.invoke(runtime, snapshot)
        }

        private fun handleGreetingTestBatch(
            runtime: AiReplyObservationRuntime, batch: ChatMessageBatch, snapshot: ChatPageSnapshot
        ) {
            AiReplyObservationRuntime::class.java.getDeclaredMethod(
                "handleMessageReadBatch", ChatMessageBatch::class.java, ChatPageSnapshot::class.java
            ).apply { isAccessible = true }.invoke(runtime, batch, snapshot)
        }

        private fun positiveTextBatch(window: String, tailKind: ChatMessageRowKind): ChatMessageBatch {
            val direct = ChatMessage("node-direct", ChatMessageDirection.INCOMING, ChatMessageType.TEXT,
                "图片", ScreenRect(0, 100, 720, 200), DirectionEvidence.LAYOUT_ID_AND_HIERARCHY,
                observationRowIndex = 0)
            val recognized = direct.copy(id = "ocr-read", content = "你好",
                bounds = ScreenRect(0, 300, 720, 400), observationRowIndex = 2)
            fun textRow(message: ChatMessage) = ChatMessageRowClassification(
                requireNotNull(message.observationRowIndex), message.bounds, ChatMessageRowKind.CHAT_MESSAGE,
                ChatMessageRowReason.FORMAL_MESSAGE_BODY, ChatMessageType.TEXT, message.direction,
                message.directionEvidence, message.contentQuality)
            val rows = listOf(textRow(direct),
                ChatMessageRowClassification(1, ScreenRect(0, 200, 720, 300), ChatMessageRowKind.NON_MESSAGE,
                    ChatMessageRowReason.NO_CHAT_MESSAGE_OWNERSHIP),
                textRow(recognized),
                ChatMessageRowClassification(3, ScreenRect(0, 400, 720, 500), tailKind,
                    if (tailKind == ChatMessageRowKind.NON_MESSAGE) ChatMessageRowReason.NO_CHAT_MESSAGE_OWNERSHIP
                    else ChatMessageRowReason.INCOMPLETE_STRUCTURE))
            val list = ScreenRect(0, 0, 720, 1400)
            val target = ChatMessageOcrTarget(2, recognized.bounds, ScreenRect(140, 320, 340, 370),
                ScreenRect(140, 320, 340, 370), ScreenRect(20, 310, 90, 380),
                explicitDirectionHint = ChatMessageDirection.INCOMING,
                explicitDirectionEvidence = DirectionEvidence.LAYOUT_ID_AND_HIERARCHY,
                identityDirectionHint = ChatMessageDirection.INCOMING, bodyOwnershipConfirmed = true)
            val tokens = listOf(OcrContentToken(OcrContentKind.TEXT, OcrTokenStatus.RECOGNIZED, "你好",
                OcrTokenSource.OCR_LINE, 0, OcrContentRect(0, 0, 80, 30)))
            return ChatMessageBatch(MessageReadStatus.SUCCESS, window, listOf(direct, recognized),
                4, 2, false, 1L, coordinateListBounds = list, ocrTargets = listOf(target),
                ocrAttempted = true, ocrAttemptedTargetCount = 1, ocrRecognizedTargetCount = 1,
                ocrSampleTextByRowIndex = mapOf(2 to "你好"), ocrTokensByRowIndex = mapOf(2 to tokens),
                ocrTextProjectionsByRowIndex = mapOf(2 to OcrTextProjection("你好",
                    OcrTextProjectionStatus.COMPLETE, listOf(0), emptyList())),
                rowClassifications = rows, completeEffectiveTailRowBounds =
                    ChatMessageBatch.resolveCompleteEffectiveTail(rows, 3, mapOf(2 to recognized.bounds), list, true))
        }

        fun verifyPositiveMessageSequenceAndMixedEvidence() {
            val batch = positiveTextBatch("shared-window", ChatMessageRowKind.NON_MESSAGE)
            val direct = batch.messages.first()
            val recognized = batch.messages.last()
            assertEquals(listOf(0, 2), batch.effectiveRows.map { it.rowIndex })
            assertTrue(batch.areConsecutiveEffectiveMessages(recognized, direct))
            assertTrue(batch.hasCompleteEffectiveMessageSequence())
            assertTrue(batch.hasCompleteEffectiveTail(recognized))
            assertEquals(listOf("图片", "你好"),
                requireNotNull(VisibleDraftContext.build(batch)).messages.map { it.content })
            assertEquals("图片", AiSafeConversationText.visible(batch, direct))
            assertNull(AiSafeConversationText.visible(batch.copy(ocrTextProjectionsByRowIndex = emptyMap()), recognized))
            assertNull(AiSafeConversationText.visible(batch.copy(ocrTokensByRowIndex = emptyMap()), recognized))
            val missing = batch.copy(rowClassifications = batch.rowClassifications.filterNot { it.rowIndex == 1 })
            assertFalse(missing.areConsecutiveEffectiveMessages(recognized, direct))
            assertFalse(missing.hasCompleteEffectiveMessageSequence())
            val unresolved = positiveTextBatch("shared-window", ChatMessageRowKind.UNKNOWN)
            assertEquals("你好", AiSafeConversationText.visible(unresolved, unresolved.messages.last()))
            assertFalse(unresolved.hasCompleteEffectiveTail(unresolved.messages.last()))
            assertNull(VisibleDraftContext.build(unresolved))
        }



        /** A complete owned row is not necessarily a classified payload. Synthetic data only. */
        private fun visualPayloadObservation(
            window: String, type: ChatMessageType, sequence: Long, olderText: Boolean = false
        ): ChatMessageBatch {
            val tailIndex = if (olderText) 1 else 0
            val tail = ChatMessage("visual-tail", ChatMessageDirection.INCOMING, type, null,
                ScreenRect(0, 300, 720, 400), DirectionEvidence.LAYOUT_ID_AND_HIERARCHY,
                MessageContentQuality.AMBIGUOUS, observationRowIndex = tailIndex)
            val older = ChatMessage("older-text", ChatMessageDirection.INCOMING, ChatMessageType.TEXT,
                "测试文字", ScreenRect(0, 100, 720, 200), DirectionEvidence.LAYOUT_ID_AND_HIERARCHY,
                observationRowIndex = 0)
            val messages = if (olderText) listOf(older, tail) else listOf(tail)
            val rows = messages.map { message -> ChatMessageRowClassification(
                requireNotNull(message.observationRowIndex), message.bounds, ChatMessageRowKind.CHAT_MESSAGE,
                if (message.type in setOf(ChatMessageType.IMAGE, ChatMessageType.VOICE, ChatMessageType.VIDEO))
                    ChatMessageRowReason.CLASSIFIED_MEDIA_BODY else ChatMessageRowReason.FORMAL_MESSAGE_BODY,
                message.type, message.direction, message.directionEvidence, message.contentQuality)
            }
            val list = ScreenRect(0, 0, 720, 1400)
            val target = ChatMessageOcrTarget(tailIndex, tail.bounds, ScreenRect(140, 320, 340, 370),
                ScreenRect(140, 320, 340, 370), ScreenRect(20, 310, 90, 380),
                explicitDirectionHint = ChatMessageDirection.INCOMING,
                explicitDirectionEvidence = DirectionEvidence.LAYOUT_ID_AND_HIERARCHY,
                identityDirectionHint = ChatMessageDirection.INCOMING, bodyOwnershipConfirmed = true)
            val unresolved = type == ChatMessageType.UNKNOWN
            return ChatMessageBatch(MessageReadStatus.SUCCESS, window, messages, rows.size, rows.size,
                false, sequence, coordinateListBounds = list,
                ocrTargets = if (unresolved) listOf(target) else emptyList(),
                ocrAttempted = unresolved, ocrAttemptedTargetCount = if (unresolved) 1 else 0,
                ocrRecognizedTargetCount = if (unresolved) 1 else 0,
                observationBatchId = "visual-observation-$sequence", rowClassifications = rows,
                completeEffectiveTailRowBounds = ChatMessageBatch.resolveCompleteEffectiveTail(
                    rows, tailIndex, mapOf(tailIndex to tail.bounds), list, true))
        }

        fun verifyRecognizedTextBearingGlyphProjectionAtModelBoundary() {
            val line = OcrContentRect(8, 10, 90, 60)
            val visual = OcrContentRect(10, 15, 46, 55)
            val marker = OcrContentToken(OcrContentKind.PLACEHOLDER, OcrTokenStatus.UNVERIFIED,
                com.freedom.features.aireply.domain.message.OcrUncertaintyMarkers.UNCERTAIN_SYMBOL_ONLY,
                OcrTokenSource.VISUAL_GUARD, 0, line, visual)
            val text = OcrContentToken(OcrContentKind.TEXT, OcrTokenStatus.AMBIGUOUS,
                " 月嘛", OcrTokenSource.OCR_LINE, 0, line)
            val raw = marker.text + text.text
            val proof = com.freedom.features.aireply.domain.message.OcrRegionalTextEvidence(99, 75, 0.94f,
                com.freedom.features.aireply.domain.message.OcrIsolatedTextEvidence(
                    OcrContentRect(0, 0, 48, 75), OcrContentRect(10, 15, 46, 55), "月", 0.95f),
                com.freedom.features.aireply.domain.message.OcrIsolatedTextEvidence(
                    OcrContentRect(48, 0, 99, 75), OcrContentRect(52, 15, 88, 55), "吗", 0.96f))
            val source = visualPayloadObservation("regional-ocr-window", ChatMessageType.UNKNOWN, 1L)
            val message = source.messages.single().copy(type = ChatMessageType.TEXT, content = raw)
            val tokens = listOf(marker.copy(regionalTextEvidence = proof), text)
            val projected = OcrTextProjection("月吗", OcrTextProjectionStatus.PARTIAL, listOf(0), emptyList())
            val batch = source.copy(messages = listOf(message),
                rowClassifications = source.rowClassifications.map { it.copy(contentType = ChatMessageType.TEXT) },
                ocrTokensByRowIndex = mapOf(0 to tokens), ocrTextProjectionsByRowIndex = mapOf(0 to projected))
            assertEquals("月吗", AiSafeConversationText.visible(batch, message))
            assertEquals("月吗", VisibleDraftContext.build(batch)?.messages?.single()?.content)
            assertNull(AiSafeConversationText.visible(batch.copy(ocrTextProjectionsByRowIndex =
                mapOf(0 to projected.copy(text = "伪造文字"))), message))
            assertNull(VisibleDraftContext.build(batch.copy(ocrTokensByRowIndex = mapOf(0 to listOf(marker, text)))))
            val unknown = batch.copy(messages = listOf(message.copy(direction = ChatMessageDirection.UNKNOWN)),
                rowClassifications = batch.rowClassifications.map { it.copy(direction = ChatMessageDirection.UNKNOWN) })
            assertNull(VisibleDraftContext.build(unknown))
            assertEquals("月吗", AiSafeConversationText.legacy("🈷️吗"))
            assertEquals("VS無", AiSafeConversationText.legacy("🆚🈚️"))
            assertNull(AiSafeConversationText.legacy("🏠"))
        }

        private fun unreadableOcrObservation(window: String, sequence: Long,
            digest: String = "a".repeat(64)): ChatMessageBatch {
            val base = visualPayloadObservation(window, ChatMessageType.UNKNOWN, sequence)
            val line = OcrContentRect(8, 10, 90, 60)
            val marker = OcrContentToken(OcrContentKind.PLACEHOLDER, OcrTokenStatus.UNVERIFIED,
                com.freedom.features.aireply.domain.message.OcrUncertaintyMarkers.UNCERTAIN_SYMBOL_ONLY,
                OcrTokenSource.VISUAL_GUARD, 0, line, OcrContentRect(10, 15, 46, 55),
                unreadableVisualEvidence = com.freedom.features.aireply.domain.message.OcrUnreadableVisualEvidence(
                    digest, com.freedom.features.aireply.domain.message.OcrVisualReadFailure.OCR_TEXT_CONFLICT))
            val text = OcrContentToken(OcrContentKind.TEXT, OcrTokenStatus.AMBIGUOUS,
                " 月嘛", OcrTokenSource.OCR_LINE, 0, line)
            return base.copy(ocrTokensByRowIndex = mapOf(0 to listOf(marker, text)),
                ocrSampleTextByRowIndex = mapOf(0 to marker.text + text.text),
                ocrLineCountByRowIndex = mapOf(0 to 1))
        }

        fun verifyUnreadableOcrRequiresThreeFreshExactCrops() {
            val privateOwner = PrivateMessagesTraversalTaskExecutor()
            var visit = "visual-visit"
            fun observe(batch: ChatMessageBatch): Boolean {
                assertNull(VisibleDraftContext.build(batch))
                return privateOwner.observeStableVisualReadFailure(batch, VisibleDraftContext.assess(batch), visit)
            }
            val window = "unreadable-window"
            val first = unreadableOcrObservation(window, 1L)
            val admission = VisibleDraftContext.assess(first)
            assertEquals(VisibleDraftContext.RecoveryAction.VERIFY_STABLE_UNREADABLE_OCR, admission.recoveryAction)
            assertNull(VisibleDraftContext.stableVisualDeferralKey(first.copy(), admission))
            assertFalse(observe(first))
            assertFalse(observe(first.copy(capturedAtMillis = 2L))) // repeated observation
            assertFalse(observe(unreadableOcrObservation(window, 2L)))
            assertFalse(observe(unreadableOcrObservation(window, 3L, "b".repeat(64))))
            assertFalse(observe(unreadableOcrObservation(window, 4L, "b".repeat(64))))
            assertFalse(observe(unreadableOcrObservation(window, 5L, "b".repeat(64))
                .copy(ocrRetryableFailure = true)))
            assertFalse(observe(unreadableOcrObservation(window, 6L)))
            assertFalse(observe(unreadableOcrObservation(window, 7L)))
            assertTrue(observe(unreadableOcrObservation(window, 8L)))
            privateOwner.clearPrivateReadAndModelRetry()
            visit = "next-visual-visit"
            assertFalse(observe(unreadableOcrObservation(window, 9L)))
            for (invalid in listOf(first.copy(ocrFailedTargetCount = 1),
                first.copy(ocrAdmissionDeferred = true),
                first.copy(truncated = true),
                first.copy(ocrTargets = first.ocrTargets.map { it.copy(bodyOwnershipConfirmed = false) }),
                first.copy(messages = first.messages.map { it.copy(direction = ChatMessageDirection.UNKNOWN) },
                    rowClassifications = first.rowClassifications.map { it.copy(direction = ChatMessageDirection.UNKNOWN) }),
                first.copy(ocrTokensByRowIndex = emptyMap()))) {
                assertEquals(VisibleDraftContext.RecoveryAction.READ_ONLY_RECHECK,
                    VisibleDraftContext.assess(invalid).recoveryAction)
                assertFalse(observe(invalid))
            }
        }

        fun verifyUnknownPayloadCannotProveVisualDeferral() {
            val privateOwner = PrivateMessagesTraversalTaskExecutor()
            var visit = "visit-0"
            val window = "visual-proof-window"
            fun observe(batch: ChatMessageBatch): Boolean =
                privateOwner.observeStableVisualReadFailure(batch, VisibleDraftContext.assess(batch), visit)

            for (sequence in 1L..3L) {
                val unknown = visualPayloadObservation(window, ChatMessageType.UNKNOWN, sequence)
                assertTrue(unknown.hasCompleteEffectiveTail(unknown.messages.single()))
                val admission = VisibleDraftContext.assess(unknown)
                assertFalse(admission.accepted)
                assertTrue(admission.retryable)
                assertEquals(VisibleDraftContext.RecoveryAction.READ_ONLY_RECHECK, admission.recoveryAction)
                assertNull(VisibleDraftContext.stableVisualDeferralKey(unknown, admission))
                assertFalse(observe(unknown))
                assertNull(VisibleDraftContext.build(unknown))
            }
            // A newer UNKNOWN must not let an older incoming text become the reply target.
            val unknownWithText = visualPayloadObservation(window, ChatMessageType.UNKNOWN, 4L, olderText = true)
            assertTrue(unknownWithText.hasCompleteEffectiveMessageSequence())
            assertNull(VisibleDraftContext.replyTarget(unknownWithText))
            assertEquals(VisibleDraftContext.RecoveryAction.READ_ONLY_RECHECK,
                VisibleDraftContext.assess(unknownWithText).recoveryAction)

            for (type in listOf(ChatMessageType.EMOJI, ChatMessageType.IMAGE,
                    ChatMessageType.VOICE, ChatMessageType.VIDEO)) {
                privateOwner.clearPrivateReadAndModelRetry()
                visit += "-next"
                val first = visualPayloadObservation(window, type, 10L)
                val admission = VisibleDraftContext.assess(first)
                assertEquals(VisibleDraftContext.RecoveryAction.VERIFY_STABLE_VISUAL, admission.recoveryAction)
                assertTrue(VisibleDraftContext.stableVisualDeferralKey(first, admission) != null)
                assertNull(VisibleDraftContext.stableVisualDeferralKey(first.copy(), admission))
                assertFalse(observe(first))
                assertFalse(observe(first.copy(capturedAtMillis = 11L))) // same observation ID
                assertFalse(observe(first.copy(observationBatchId = "new-id-old-time"))) // same time
                val unknown = visualPayloadObservation(window, ChatMessageType.UNKNOWN, 12L)
                assertFalse(observe(unknown)) // independently unresolved evidence breaks stability
                assertFalse(observe(visualPayloadObservation(window, type, 13L)))
                assertTrue(observe(visualPayloadObservation(window, type, 14L)))
                privateOwner.clearPrivateReadAndModelRetry()
                visit += "-next"
                assertFalse(observe(visualPayloadObservation(window, type, 15L)))

                val withText = visualPayloadObservation(window, type, 20L, olderText = true)
                assertEquals("测试文字", VisibleDraftContext.replyTarget(withText)?.content)
                val olderUnknown = withText.messages.first().copy(type = ChatMessageType.UNKNOWN,
                    content = null, contentQuality = MessageContentQuality.AMBIGUOUS)
                val blocked = withText.copy(messages = listOf(olderUnknown, withText.messages.last()),
                    rowClassifications = withText.rowClassifications.map { row ->
                        if (row.rowIndex == 0) row.copy(contentType = ChatMessageType.UNKNOWN,
                            contentQuality = MessageContentQuality.AMBIGUOUS) else row
                    })
                assertNull(VisibleDraftContext.replyTarget(blocked))
                assertEquals(VisibleDraftContext.RecoveryAction.READ_ONLY_RECHECK,
                    VisibleDraftContext.assess(blocked).recoveryAction)

                val mismatch = first.copy(rowClassifications = first.rowClassifications.map {
                    it.copy(contentType = ChatMessageType.UNKNOWN)
                })
                assertEquals(VisibleDraftContext.RecoveryAction.READ_ONLY_RECHECK,
                    VisibleDraftContext.assess(mismatch).recoveryAction)
                assertNull(VisibleDraftContext.stableVisualDeferralKey(mismatch, VisibleDraftContext.assess(mismatch)))
                val retryable = first.copy(ocrRetryableFailure = true)
                assertNull(VisibleDraftContext.stableVisualDeferralKey(retryable, VisibleDraftContext.assess(retryable)))
            }
        }

        /** Use the actual greeting Runtime and its original binding/return owner, not a
         * synthetic return decision. UNKNOWN never invokes the visual deferral port. */
        fun verifyGreetingUnknownPayloadRecoversWithoutPrematureReturn(
            confirmedVisual: Boolean = false, unreadableMixed: Boolean = false
        ) {
            val scheduler = SharedRuntimeTestScheduler()
            val logs = ArrayList<String>()
            val diagnostics = mutableListOf<RunDiagnosticInput>()
            var drafts = 0
            val port = greetingDraftTestPort().apply {
                page = page.copy(windowGeneration = requireNotNull(page.messageListTarget).window.generation)
                simulateStructureThenOcr = false
                ocrDebugTextByRowIndex = null
                detailSearchBatchOverride = { current ->
                    visualPayloadObservation(requireNotNull(windowSessionKey(current)),
                        ChatMessageType.UNKNOWN, messageReads.toLong())
                }
            }
            val runtime = greetingRuntimeFixture(scheduler, port, logs, { observed ->
                assertEquals("你好", VisibleDraftContext.replyTarget(observed)?.content)
                drafts++
                true
            }, readDiagnostics = diagnostics)
            val flow = activateGreetingTestFlow(runtime)
            readGreetingTestMessages(runtime, port.page)
            scheduler.drainImmediateTasks()
            assertTrue(flow.greetingChatBinding != null)
            val window = requireNotNull(windowSessionKey(port.page))
            for (sequence in 100L..102L) {
                handleGreetingTestBatch(runtime,
                    visualPayloadObservation(window, ChatMessageType.UNKNOWN, sequence), port.page)
            }
            assertEquals(0, drafts)
            assertEquals(0, port.greetingVisualDeferralCalls)
            assertEquals(0, port.greetingDetailSuccessfulCompletions)
            assertEquals(0, port.greetingSendJournalWrites)
            assertEquals(0, port.navigateBackCalls)
            assertTrue(logs.any { it.contains("nextAction=READ_ONLY_RECHECK") &&
                it.contains("LATEST_VISUAL_CONTENT_OR_DIRECTION_UNCONFIRMED") })
            assertTrue(diagnostics.any { it.eventType == "AI_MESSAGE_READ_BLOCKED" })
            assertTrue(flow.greetingChatBinding != null)
            if (unreadableMixed) {
                val first = unreadableOcrObservation(window, 103L)
                handleGreetingTestBatch(runtime, first, port.page)
                handleGreetingTestBatch(runtime, first.copy(capturedAtMillis = 104L), port.page)
                assertEquals(0, port.greetingVisualDeferralCalls)
                handleGreetingTestBatch(runtime, unreadableOcrObservation(window, 105L), port.page)
                assertEquals(0, port.greetingVisualDeferralCalls)
                handleGreetingTestBatch(runtime, unreadableOcrObservation(window, 106L), port.page)
                assertEquals(1, port.greetingVisualDeferralCalls)
                assertTrue(logs.any { it.contains("GREETING_READ_DEFERRED") && it.contains("OCR_TEXT_CONFLICT") })
                assertTrue(diagnostics.any { it.eventType == "AI_MESSAGE_READ_BLOCKED" &&
                    it.reason == "OCR_VISUAL_CONTENT_UNRESOLVED" })
                assertEquals(0, drafts)
                assertEquals(0, port.greetingDetailSuccessfulCompletions)
                assertEquals(0, port.greetingSendJournalWrites)
                return
            }
            if (confirmedVisual) {
                // The prior UNKNOWN observations cannot count towards a legal visual
                // deferral. Exercise the actual Runtime -> task flow -> adapter port.
                val firstVisual = visualPayloadObservation(window, ChatMessageType.IMAGE, 103L)
                handleGreetingTestBatch(runtime, firstVisual, port.page)
                assertEquals(0, port.greetingVisualDeferralCalls)
                handleGreetingTestBatch(runtime, firstVisual.copy(capturedAtMillis = 104L), port.page)
                assertEquals(0, port.greetingVisualDeferralCalls)
                handleGreetingTestBatch(runtime,
                    visualPayloadObservation(window, ChatMessageType.IMAGE, 105L), port.page)
                assertEquals(1, port.greetingVisualDeferralCalls)
                assertTrue(logs.any { it.contains("GREETING_READ_DEFERRED") })
                assertEquals(0, drafts)
                assertEquals(0, port.greetingDetailSuccessfulCompletions)
                assertEquals(0, port.greetingSendJournalWrites)
                return
            }
            handleGreetingTestBatch(runtime, positiveTextBatch(window, ChatMessageRowKind.NON_MESSAGE).copy(
                capturedAtMillis = 103L, observationBatchId = "fresh-confirmed-text"), port.page)
            assertEquals(1, drafts)
            assertEquals(0, port.greetingVisualDeferralCalls)
            assertEquals(0, port.greetingSendJournalWrites)
        }

        /** Actual shared Runtime/Coordinator read admission: an unresolved suffix may
         * forbid a reply but cannot prevent OCR for the already positive body. */
        fun verifyGreetingPositiveOcrBeforeTailDecision() {
            for (kind in listOf(ChatMessageRowKind.NON_MESSAGE, ChatMessageRowKind.UNKNOWN)) {
                val scheduler = SharedRuntimeTestScheduler()
                var ocrReady = false
                val port = greetingDraftTestPort().apply {
                    page = page.copy(windowGeneration = requireNotNull(page.messageListTarget).window.generation)
                    deferNextOcrRead = true
                    detailSearchBatchOverride = { page ->
                        val full = positiveTextBatch(requireNotNull(windowSessionKey(page)), kind)
                        if (ocrReady) full else full.copy(
                            status = MessageReadStatus.MESSAGE_TEXT_NOT_EXPOSED,
                            messages = listOf(full.messages.first()), ocrAttempted = false,
                            ocrAttemptedTargetCount = 0, ocrRecognizedTargetCount = 0,
                            ocrSampleTextByRowIndex = emptyMap(), ocrTokensByRowIndex = emptyMap(),
                            ocrTextProjectionsByRowIndex = emptyMap(),
                            rowClassifications = full.rowClassifications.map { row ->
                                if (row.rowIndex == 2) row.copy(contentType = ChatMessageType.UNKNOWN,
                                    contentQuality = MessageContentQuality.UNVERIFIED) else row
                            })
                    }
                }
                val logs = ArrayList<String>()
                val diagnostics = mutableListOf<RunDiagnosticInput>()
                var drafts = 0
                val runtime = greetingRuntimeFixture(scheduler, port, logs, { observed ->
                    assertEquals("你好", VisibleDraftContext.replyTarget(observed)?.content)
                    drafts++
                    true
                }, readDiagnostics = diagnostics)
                val flow = activateGreetingTestFlow(runtime)
                readGreetingTestMessages(runtime, port.page)
                scheduler.drainImmediateTasks()
                assertTrue(flow.greetingChatBinding != null)
                assertEquals("OCR must run for a positive body even if the later row is unresolved",
                    1, port.ocrAsyncReadRequests)
                assertEquals(0, drafts)
                ocrReady = true
                port.completeDeferredOcrRead()
                scheduler.drainImmediateTasks()
                assertEquals(if (kind == ChatMessageRowKind.NON_MESSAGE) 1 else 0, drafts)
                val faults = diagnostics.filter { it.eventType == "AI_MESSAGE_READ_BLOCKED" }
                if (kind == ChatMessageRowKind.NON_MESSAGE) {
                    assertTrue(faults.isEmpty())
                } else {
                    val trigger = faults.single()
                    assertEquals("FAULT_AT_TRIGGER", trigger.inputOriginEvidence)
                    assertEquals("LATEST_EFFECTIVE_ROW_UNCONFIRMED", trigger.reason)
                    assertEquals(port.page.messageListTarget?.window?.windowId, trigger.windowId)
                    assertEquals(port.page.windowGeneration, trigger.pageGeneration)
                    assertEquals(ReceivedGreetingsTaskController.TASK_ID, trigger.taskId)
                    assertTrue(trigger.traceId?.isNotBlank() == true)
                    assertTrue(diagnostics.none { it.eventType == "AI_MESSAGE_READ_ADMITTED" })
                    val sameWindow = requireNotNull(windowSessionKey(port.page))
                    val repeated = positiveTextBatch(sameWindow, ChatMessageRowKind.UNKNOWN).copy(
                        capturedAtMillis = 2L, observationBatchId = "fresh-blocked-observation")
                    handleGreetingTestBatch(runtime, repeated, port.page)
                    handleGreetingTestBatch(runtime, repeated, port.page)
                    val readFaults = diagnostics.filter { it.eventType == "AI_MESSAGE_READ_BLOCKED" }
                    assertEquals(2, readFaults.size)
                    assertEquals(trigger.traceId, readFaults.last().traceId)
                    assertEquals("RECHECK_OBSERVATION", readFaults.last().inputOriginEvidence)
                    assertEquals(0, drafts)
                    val restored = positiveTextBatch(sameWindow, ChatMessageRowKind.NON_MESSAGE).copy(
                        capturedAtMillis = 3L, observationBatchId = "fresh-recovered-observation")
                    handleGreetingTestBatch(runtime, restored, port.page)
                    assertEquals(1, drafts)
                    val recovered = diagnostics.single { it.eventType == "AI_MESSAGE_READ_ADMITTED" }
                    assertEquals(trigger.traceId, recovered.traceId)
                    assertEquals(trigger.windowId, recovered.windowId)
                    assertEquals(trigger.requestGeneration, recovered.requestGeneration)
                    assertEquals("READ_ADMITTED", recovered.result)
                }
                assertEquals(0, port.greetingDetailSuccessfulCompletions)
                assertEquals(0, port.greetingSendJournalWrites)
            }
        }

        /** Shared observation boundary: an obscured detail is never a verified departure or a write permit. */
        fun verifySameWindowPartialDetailIsNotConfirmed() {
            val semantics = AiReplyPageObservationSemantics()
            val confirmed = chatDetailSnapshot(windowGeneration = 6L).copy(
                windowGeneration = 6L,
                chatHeaderDiagnostic = ChatHeaderNodeDiagnostic(found = true, isVisibleToUser = true, boundsValid = true)
            )
            val obscured = confirmed.copy(
                pageKind = ChatPageKind.NON_CHAT,
                chatHeaderDiagnostic = ChatHeaderNodeDiagnostic(found = true, isVisibleToUser = false, boundsValid = true)
            )
            fun observe(page: ChatPageSnapshot, previous: ChatPageSnapshot? = confirmed) =
                semantics.classify(page, previous, confirmed.packageName)
            val unavailable = observe(obscured)
            assertEquals(ObservationStatus.TEMPORARILY_UNAVAILABLE, unavailable.status)
            assertEquals("SAME_WINDOW_CHAT_DETAIL_EVIDENCE_UNAVAILABLE", unavailable.reason)
            assertEquals(ChatPageKind.NON_CHAT, unavailable.snapshot?.pageKind)
            assertEquals(ObservationStatus.TEMPORARILY_UNAVAILABLE, observe(obscured.copy(chatTitleText = null)).status)
            // A fresh verified detail, not the old snapshot, is needed to exit the hold.
            assertEquals(ObservationStatus.CONFIRMED_PAGE, observe(confirmed.copy()).status)
            // Preserve existing confirmed other-route behavior; don't manufacture continuity.
            val otherWindow = WindowRef("com.immomo.momo", "ChatActivity", 6L, 2)
            assertEquals(ObservationStatus.CONFIRMED_PAGE, observe(obscured.copy(
                messageListTarget = NodeTarget(otherWindow, NodePath(listOf(1, 2))),
                inputFieldTarget = NodeTarget(otherWindow, NodePath(listOf(1, 3)))
            )).status)
            assertEquals(ObservationStatus.CONFIRMED_PAGE, observe(obscured.copy(
                chatTitleText = "与Different Contact对话"
            )).status)
            assertEquals(ObservationStatus.CONFIRMED_PAGE, observe(obscured.copy(
                chatHeaderDiagnostic = null, messageListTarget = null, inputFieldTarget = null
            )).status)
            assertEquals(ObservationStatus.CONFIRMED_PAGE, observe(obscured.copy(
                pageKind = ChatPageKind.CHAT_LIST
            )).status)
            assertEquals(ObservationStatus.CONFIRMED_PAGE, observe(obscured, null).status)
        }

        /** G-PRIVATE: reproduce the manual detail admission boundary without raw device data. */
        fun verifyDiagnosticEvidenceOverflowDoesNotBlockPrivateDetail(composerMissing: Boolean = false) {
            val scheduler = SharedRuntimeTestScheduler()
            val coordinator = TaskCoordinator(UiOperationOwnershipCoordinator())
            val logs = ArrayList<String>()
            var recoveryReadinessReads = 0
            val port = FakeChatPort().apply {
                sessionRunEnabled = true
                verifiedMessageWorkAreaNavigationSupported = true
                observedDetailIdentityEnabled = true
            }
            val runtime = AiReplyObservationRuntime(
                scheduler = scheduler,
                sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
                chatPagePort = port,
                chatMessagePort = port,
                chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
                gesturePolicy = NoOpGestureApi,
                taskCoordinator = coordinator,
                targetPackage = { "com.immomo.momo" },
                isAiReplyActive = { true },
                onLog = logs::add,
                inspectAndroidRecoveryReadiness = { page ->
                    recoveryReadinessReads++
                    testAndroidRecoveryReadiness(page)
                },
                fullInspectionDebounceMs = 300L,
                regionRefreshDebounceMs = 500L
            )
            assertTrue(runtime.preparePageSelectedStartup(PrivateMessagesTaskController.TASK_ID))
            val claimParent = runtime.javaClass.getDeclaredMethod(
                "claimTaskOwnership", String::class.java, String::class.java, Boolean::class.javaPrimitiveType
            ).apply { isAccessible = true }
            assertTrue(claimParent.invoke(
                runtime, PrivateMessagesTaskController.TASK_ID, "fixture: parent route admitted", false
            ) as Boolean)
            val gate = AiReplyObservationRuntime::class.java.getDeclaredMethod(
                "handlePrivateStartupDetailOwnership",
                ObservationResult::class.java, ChatPageSnapshot::class.java, String::class.java
            ).apply { isAccessible = true }
            val route = ChatDetailRecoveryRouteAdapter {}.routeId
            val semantics = AiReplyPageObservationSemantics()
            val complete = chatDetailSnapshot(windowGeneration = 4L).copy(
                windowGeneration = 4L,
                nodeTreeProbeVisitedNodeCount = 188,
                nodeTreeProbeTruncated = true,
                nodeTreeProbeWalkTruncated = false,
                nodeTreeProbeEvidenceTruncated = true
            )
            val noComposer = complete.copy(inputFieldTarget = null, editableInputCount = 0, sendActionCount = 0)
            val overflow = if (composerMissing) noComposer else complete
            assertEquals(
                overflow.messageListTarget?.window,
                ObservedPrivateChatIdentityTarget(noComposer, 0L, "visit").sourceWindow()
            )
            val wrongComposerWindow = overflow.copy(
                inputFieldTarget = NodeTarget(
                    WindowRef("com.immomo.momo", "ChatActivity", 5L, 1), NodePath(listOf(1, 3))
                )
            )
            assertNull(ObservedPrivateChatIdentityTarget(wrongComposerWindow, 0L, "visit").sourceWindow())
            val incomplete = overflow.copy(
                nodeTreeProbeWalkTruncated = true, nodeTreeProbeWalkStopReason = "TIME_BUDGET"
            )
            val legacyIncomplete = overflow.copy(
                nodeTreeProbeWalkTruncated = null, nodeTreeProbeEvidenceTruncated = null
            )
            fun observe(page: ChatPageSnapshot) {
                port.page = page
                val fresh = port.inspectChatPage()
                assertTrue(gate.invoke(runtime, semantics.classify(fresh, null, fresh.packageName), fresh, route) as Boolean)
            }
            fun assertNotAdmitted() {
                assertEquals(PrivateMessagesTaskController.TASK_ID, coordinator.activeTaskId())
                assertTrue(logs.none { it.contains("OBSERVED_PRIVATE_CHAT_BOUND") })
                assertEquals(0, port.messageReads)
                assertEquals(0, port.navigateBackCalls)
            }
            assertNull(ObservedPrivateChatIdentityTarget(incomplete, 0L, "visit").sourceWindow())
            assertNull(ObservedPrivateChatIdentityTarget(legacyIncomplete, 0L, "visit").sourceWindow())
            val readinessReadsBefore = recoveryReadinessReads
            observe(legacyIncomplete)
            assertNotAdmitted()
            observe(overflow.copy(chatTitleText = null))
            assertNotAdmitted()
            observe(wrongComposerWindow)
            assertNotAdmitted()
            observe(overflow)
            assertNotAdmitted()
            // A genuinely incomplete tree must reset the two-snapshot proof.
            observe(incomplete)
            assertNotAdmitted()
            assertTrue(logs.any { it.contains("detailReason=NODE_TREE_TRUNCATED") && it.contains("walkStopReason=TIME_BUDGET") })
            observe(overflow)
            assertNotAdmitted()
            observe(overflow)
            assertEquals(PrivateMessagesTaskController.TASK_ID, coordinator.currentLease()?.taskId)
            assertTrue(logs.any { it.contains("OBSERVED_PRIVATE_CHAT_BOUND") })
            assertTrue(ObservedPrivateChatIdentityTarget(overflow, 0L, "visit").sourceWindow() != null)
            assertEquals(readinessReadsBefore, recoveryReadinessReads)
            // Admission establishes only the observed target, not permission to reply or count.
            assertEquals(0, port.messageReads)
            assertEquals(0, port.navigateBackCalls)
            if (composerMissing) {
                observeRecovery(runtime)
                val captured = requireNotNull(port.observedDetailTarget)
                assertNull(captured.snapshot.inputFieldTarget)
                assertEquals(noComposer.messageListTarget?.window, captured.sourceWindow())
                val originalLease = coordinator.currentLease()
                port.observedDetailOutcome = ContactIdentityCaptureOutcome.completed(ContactRowIdentity(
                    snapshotId = "profile-proof", temporaryUserId = "observed-visit",
                    contactId = "verified-private-contact", confidence = ContactIdentityConfidence.PLATFORM_ID_VERIFIED
                ))
                port.observedDetailReturnPending = true
                observeRecovery(runtime)
                assertFalse(port.observedDetailReturnPending)
                assertTrue(logs.any { it.contains("OBSERVED_PRIVATE_CHAT_IDENTITY_VERIFIED") })
                assertFalse(logs.any { it.contains("OBSERVED_PRIVATE_BUSINESS_ADMITTED") })
                assertEquals(0, port.messageReads)
                assertEquals(0, port.ocrAsyncReadRequests)
                assertEquals(0, port.persistedChatSamples)
                assertEquals(originalLease, coordinator.currentLease())
                port.page = complete
                observeRecovery(runtime)
                assertTrue(logs.any { it.contains("OBSERVED_PRIVATE_BUSINESS_ADMITTED") })
                assertEquals(originalLease, coordinator.currentLease())
            }
            runtime.reset("test stop")
        }

        private fun requestRecovery(runtime: AiReplyObservationRuntime, taskId: String, reason: String) =
            AiReplyObservationRuntime::class.java.getDeclaredMethod(
                "requestUnifiedPauseAndCheckpoint", String::class.java, String::class.java
            ).apply { isAccessible = true }.invoke(runtime, taskId, reason) as Boolean

        private fun startPrivateRunFixture(runtime: AiReplyObservationRuntime) {
            if (!runtime.preparePageSelectedStartup(
                    PrivateMessagesTaskController.TASK_ID, resumeInterruptedRun = true
                )) return
            runtime.requestPageRouteObservation()
            assertTrue(runtime.javaClass.getDeclaredMethod(
                "claimTaskOwnership", String::class.java, String::class.java, Boolean::class.javaPrimitiveType
            ).apply { isAccessible = true }.invoke(
                runtime, PrivateMessagesTaskController.TASK_ID, "fixture: parent route admitted", false
            ) as Boolean)
        }

        private fun observeRecovery(runtime: AiReplyObservationRuntime) {
            AiReplyObservationRuntime::class.java.getDeclaredMethod("runFullInspection")
                .apply { isAccessible = true }.invoke(runtime)
        }


        /** Both golden reply entries exercise the actual draft coordinator, not a second state machine. */
        fun verifyDraftChunkRecovery(taskId: String) {
            val answer = "你好呀今天好吗"
            for (scenario in listOf("VERIFY_HIDDEN", "WRITE_APPLIED_UNKNOWN", "USER_EDIT", "RESET", "SEND_UNKNOWN")) {
                val scheduler = SharedRuntimeTestScheduler()
                val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
                val lease = requireNotNull(tasks.tryAcquire(taskId, 1L))
                val window = WindowRef("pkg", "activity", 7L, 21)
                val snapshot = ChatPageSnapshot("pkg", "activity", ChatPageKind.CHAT_DETAIL_CANDIDATE,
                    10, 1, 1, 1, 1, false, NodeTarget(window, NodePath(listOf(1))),
                    NodeTarget(window, NodePath(listOf(2))), chatTitleText = "与测试对话", windowGeneration = 7)
                val batch = ChatMessageBatch(MessageReadStatus.SUCCESS,
                    "pkg|21|7|conversation=${snapshot.conversationIdentityKey()}",
                    listOf(ChatMessage("id", ChatMessageDirection.INCOMING, ChatMessageType.TEXT, "你好",
                        ScreenRect(0, 10, 100, 30), DirectionEvidence.LAYOUT_ID_AND_HIERARCHY,
                        MessageContentQuality.VERIFIED)), 1, 1, false, 1L,
                    completeTailRowBounds = ScreenRect(0, 10, 100, 30))
                var ready = true
                var composer = ""
                var modelCalls = 0
                var sendCalls = 0
                val writes = mutableListOf<String>()
                val segments = linkedMapOf<String, ReplySegmentTaskRecord>()
                val journal = object : ReplySegmentTaskRepository {
                    override fun find(taskId: String) = segments[taskId]
                    override fun findByRequest(requestId: String) = segments.values.filter { it.requestId == requestId }
                    override fun findByConversation(conversationKey: String) = segments.values.filter { it.conversationKey == conversationKey }
                    override fun save(record: ReplySegmentTaskRecord) { segments[record.taskId] = record }
                    override fun update(record: ReplySegmentTaskRecord): Boolean {
                        val old = segments[record.taskId] ?: return false
                        if (!ReplySegmentTaskTransitions.isAllowed(old.status, record.status)) return false
                        segments[record.taskId] = record
                        return true
                    }
                }
                val coordinator = AiReplyDraftCoordinator(
                    configurationRepository = object : AiModelConfigurationRepository {
                        override fun load() = AiModelConfiguration(apiBaseUrl = "https://example.com/v1",
                            modelName = "test", apiKey = "test", provider = AiModelServiceProvider.DEEPSEEK)
                        override fun save(configuration: AiModelConfiguration) = Unit
                        override fun clearApiKey() = Unit
                    },
                    cloudConsent = AiModelCloudConsent { true },
                    personalizationRepository = object : AiReplyPersonalizationRepository {
                        override fun load() = AiReplyPersonalization()
                        override fun save(personalization: AiReplyPersonalization) = Unit
                    },
                    inputPort = object : ChatDraftInputPort {
                        override fun writeDraft(target: ChatDraftInputTarget, expectedText: String, text: String): ChatDraftInputResult {
                            assertEquals(lease, target.taskLease)
                            if (!ready) return ChatDraftInputResult(ChatDraftInputStatus.STALE_CHAT)
                            if (composer != expectedText) return ChatDraftInputResult(ChatDraftInputStatus.INPUT_NOT_EMPTY)
                            composer = text
                            writes += text
                            return if (scenario == "WRITE_APPLIED_UNKNOWN" && writes.size == 1)
                                ChatDraftInputResult(ChatDraftInputStatus.ACTION_REJECTED, "INPUT_SET_TEXT_REJECTED")
                            else ChatDraftInputResult(ChatDraftInputStatus.WRITTEN)
                        }
                        override fun verifyDraft(target: ChatDraftInputTarget, text: String) = ChatDraftInputResult(
                            if (!ready) ChatDraftInputStatus.STALE_CHAT
                            else if (composer == text) ChatDraftInputStatus.VERIFIED else ChatDraftInputStatus.TEXT_MISMATCH)
                    },
                    scheduler = scheduler, isAiReplyActive = { true }, onLog = {},
                    createGateway = { EngineBackedAiDecisionGateway(object : AiModelProvider {
                        override fun generate(request: AiModelRequest): AiModelResult {
                            modelCalls++
                            return AiModelResult("""{"action":"REPLY","reason":"OK","draft":"$answer"}""",
                                "fake", "fake", TokenUsage(10, 20), "stop")
                        }
                    }, AiModelCloudConsent { true }) },
                    backgroundExecutor = Executor { it.run() }, nowMillis = { 1L }, chooseRandomInt = { min, _ -> min },
                    sendPort = object : ChatDraftSendPort {
                        override fun sendDraft(target: ChatDraftInputTarget, expectedText: String, @Suppress("UNUSED_PARAMETER") onGestureResult: (com.freedom.core.accessibility.gesture.GestureExecutionResult) -> Unit): ChatDraftInputResult {
                            assertEquals(lease, target.taskLease)
                            assertTrue(ready)
                            assertEquals(answer, expectedText)
                            assertEquals(answer, composer)
                            sendCalls++
                            if (scenario == "SEND_UNKNOWN") error("dispatch result lost")
                            return if (sendCalls == 1)
                                ChatDraftInputResult(ChatDraftInputStatus.SEND_GESTURE_REJECTED, "DEFERRED_NOT_READY")
                            else ChatDraftInputResult(ChatDraftInputStatus.SEND_SUBMITTED)
                        }
                    },
                    replySegmentTaskRepository = journal, captureTaskLease = { lease },
                    capturePreSendOutgoingKeys = { _, _ -> emptySet() }
                )
                assertTrue(scenario, coordinator.generateVisibleDraft(batch, snapshot, taskId = taskId))
                runUntil(scheduler, 30) { writes.size == 1 }
                if (scenario in setOf("VERIFY_HIDDEN", "USER_EDIT", "RESET")) {
                    ready = false
                    repeat(7) { scheduler.runNext() }
                    assertEquals(1, writes.size)
                    assertEquals(0, sendCalls)
                    assertTrue(coordinator.isPending)
                    if (scenario == "RESET") {
                        coordinator.resetForRuntimeReset()
                        ready = true
                        repeat(scheduler.pendingCount()) { scheduler.runNext() }
                        assertEquals(1, writes.size)
                        assertEquals(0, sendCalls)
                        continue
                    }
                    if (scenario == "USER_EDIT") composer = "人工编辑"
                    ready = true
                    if (scenario == "USER_EDIT") {
                        runUntil(scheduler, 30) { !coordinator.isPending }
                        assertEquals("人工编辑", composer)
                        assertEquals(1, writes.size)
                        assertEquals(0, sendCalls)
                        continue
                    }
                }
                if (scenario != "SEND_UNKNOWN") {
                    runUntil(scheduler, 30) { coordinator.isSendControlRecoveryPending }
                    assertEquals(1, sendCalls)
                    assertEquals(ReplySegmentTaskStatus.PENDING_SEND, segments.values.single().status)
                }
                runUntil(scheduler, 30) { coordinator.isSendConfirmationPending }
                assertEquals(1, modelCalls)
                assertEquals(DraftSegments.split(answer) { min, _ -> min }.size, writes.size)
                assertEquals(answer, composer)
                assertEquals(if (scenario == "SEND_UNKNOWN") 1 else 2, sendCalls)
                val outgoing = batch.messages.single().copy(id = "outgoing", direction = ChatMessageDirection.OUTGOING,
                    content = answer)
                val confirmed = batch.copy(messages = listOf(outgoing), capturedAtMillis = 2L)
                if (scenario == "SEND_UNKNOWN") {
                    assertEquals(ReplySegmentTaskStatus.UNKNOWN, segments.values.single().status)
                    assertNull(coordinator.confirmSendTransaction(confirmed, snapshot).finalSendConfirmationId)
                    assertTrue(coordinator.isSendConfirmationPending)
                }
                val result = coordinator.confirmSendTransaction(confirmed.copy(capturedAtMillis = 3L), snapshot)
                assertEquals(SendConfirmationResult.CONFIRMED, result.status)
                assertTrue(!result.finalSendConfirmationId.isNullOrBlank())
                assertFalse(coordinator.isSendConfirmationPending)
                assertEquals(if (scenario == "SEND_UNKNOWN") 1 else 2, sendCalls)
            }
        }

        private fun recoveryWriteGate(runtime: AiReplyObservationRuntime, tasks: TaskCoordinator,
            taskId: String, lifecycle: PageRuntimeLifecycle = PageRuntimeLifecycle.READY): UiWriteAuthorization {
            val route = PageRuntimeSessionState(0L, taskId, RunMode.AI_REPLY, lifecycle)
            return UiWriteAuthorization(tasks, { 0L }, { RunMode.AI_REPLY }) {
                route.takeUnless {
                    if (taskId == PrivateMessagesTaskController.TASK_ID)
                        runtime.isObservedPrivateRecoveryPending() || runtime.isPrivateFollowUpWriteBlocked()
                    else runtime.isReceivedGreetingsRecoveryPending()
                }
            }
        }

        private fun assertReplyWritesBlocked(gate: UiWriteAuthorization, tasks: TaskCoordinator,
            composer: UiWriteScope) {
            val lease = requireNotNull(tasks.currentLease())
            var writes = 0
            for (scope in listOf(composer, UiWriteScope.AUTONOMOUS_GESTURE,
                UiWriteScope.GLOBAL_NAVIGATION, UiWriteScope.AUTONOMOUS_GESTURE)) {
                assertFalse(gate.permitsBound(scope, lease))
                assertNull(gate.withBoundAuthorizedWrite(scope, lease) { writes++ })
                assertNull(gate.withAuthorizedWrite(scope) { writes++ })
            }
            assertEquals(0, writes)
        }

        fun verifyUnboundPrivateRecoveryVetoesFinalWrites() {
            val scheduler = SharedRuntimeTestScheduler()
            val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
            val port = FakeChatPort().apply { sessionRunEnabled = true }
            val runtime = AiReplyObservationRuntime(
                scheduler = scheduler, sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
                chatPagePort = port, chatMessagePort = port, chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
                gesturePolicy = NoOpGestureApi, taskCoordinator = tasks,
                targetPackage = { "com.immomo.momo" }, isAiReplyActive = { true }, onLog = {},
                inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
                fullInspectionDebounceMs = 300L, regionRefreshDebounceMs = 500L
            )
            startPrivateRunFixture(runtime)
            val task = PrivateMessagesTaskController.TASK_ID
            assertEquals(task, tasks.currentLease()?.taskId)
            val gate = recoveryWriteGate(runtime, tasks, task)
            assertTrue(gate.permits(UiWriteScope.AI_COMPOSER))
            assertTrue(requestRecovery(runtime, task, "EMPTY_SNAPSHOT"))
            assertReplyWritesBlocked(gate, tasks, UiWriteScope.AI_COMPOSER)
            assertEquals(0, port.messageReads)
            assertEquals(0, port.navigateBackCalls)
        }

        fun verifyPrivateBoundDetailRecoveryIgnoresReasonSpelling() {
            val scheduler = SharedRuntimeTestScheduler()
            val coordinator = TaskCoordinator(UiOperationOwnershipCoordinator())
            val diagnostics = mutableListOf<RunDiagnosticInput>()
            val manager = UnifiedRecoveryTransactionManager({ 0L }, onDiagnosticLog = { diagnostics.add(it) })
            val logs = ArrayList<String>()
            val port = FakeChatPort().apply {
                sessionRunEnabled = true
                verifiedMessageWorkAreaNavigationSupported = true
                observedDetailIdentityEnabled = true
                page = chatDetailSnapshot(windowGeneration = 6L).copy(windowGeneration = 6L)
            }
            val runtime = AiReplyObservationRuntime(
                scheduler = scheduler, sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
                chatPagePort = port, chatMessagePort = port, chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
                gesturePolicy = NoOpGestureApi, taskCoordinator = coordinator,
                recoveryTransactionManager = manager, targetPackage = { "com.immomo.momo" },
                isAiReplyActive = { true }, onLog = logs::add,
                inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
                fullInspectionDebounceMs = 300L, regionRefreshDebounceMs = 500L
            )
            assertTrue(runtime.preparePageSelectedStartup(PrivateMessagesTaskController.TASK_ID))
            assertTrue(runtime.javaClass.getDeclaredMethod(
                "claimTaskOwnership", String::class.java, String::class.java, Boolean::class.javaPrimitiveType
            ).apply { isAccessible = true }.invoke(
                runtime, PrivateMessagesTaskController.TASK_ID, "fixture: parent route admitted", false
            ) as Boolean)
            var original = port.page
            observeRecovery(runtime)
            observeRecovery(runtime)
            assertTrue(logs.any { it.contains("OBSERVED_PRIVATE_CHAT_BOUND") })
            observeRecovery(runtime)
            assertTrue(port.observedDetailTarget != null)
            val identityLease = coordinator.currentLease()
            val identityReads = port.messageReads
            port.observedIdentityNavigationPending = true
            port.page = original.copy(packageName = "", pageKind = ChatPageKind.UNKNOWN,
                scannedNodeCount = 0, messageListCount = 0, editableInputCount = 0,
                sendActionCount = 0, messageRelatedViewIdCount = 0, chatTitleText = null,
                messageListTarget = null, inputFieldTarget = null)
            observeRecovery(runtime)
            assertNull(manager.snapshot(PrivateMessagesTaskController.TASK_ID))
            assertEquals(identityLease, coordinator.currentLease())
            assertEquals(identityReads, port.messageReads)
            assertTrue(logs.any { it.contains("IDENTITY_NAVIGATION_OBSERVATION_HELD") })
            port.observedIdentityNavigationPending = false
            val originalVisit = requireNotNull(port.observedDetailTarget).visitToken
            // Returning from a retryable ID read is navigation evidence only. A recreated
            // window must be rebound to the same visit before another capture can start.
            original = chatDetailSnapshot(windowGeneration = 7L).copy(windowGeneration = 7L)
            port.page = original
            port.observedDetailOutcome = ContactIdentityCaptureOutcome.waiting(ContactIdentityCaptureRequestResult.RETRY_LATER)
            port.observedDetailReturnPending = true
            observeRecovery(runtime)
            assertFalse(port.observedDetailReturnPending)
            assertTrue(logs.any { it.contains("OBSERVED_PRIVATE_CHAT_IDENTITY_RETRY") })
            assertFalse(logs.any { it.contains("OBSERVED_PRIVATE_BUSINESS_ADMITTED") })
            assertEquals(identityReads, port.messageReads)
            assertEquals(identityLease, coordinator.currentLease())
            observeRecovery(runtime)
            assertEquals(originalVisit, port.observedDetailTarget?.visitToken)
            assertEquals(7L, port.observedDetailTarget?.sourceWindow()?.generation)
            port.observedDetailOutcome = ContactIdentityCaptureOutcome.completed(ContactRowIdentity(
                snapshotId = "verified-profile", temporaryUserId = "row",
                contactId = "verified-private-contact", confidence = ContactIdentityConfidence.PLATFORM_ID_VERIFIED
            ))
            port.observedDetailReturnPending = true
            observeRecovery(runtime)
            assertTrue(logs.any { it.contains("OBSERVED_PRIVATE_BUSINESS_ADMITTED") })
            val gate = recoveryWriteGate(runtime, coordinator, PrivateMessagesTaskController.TASK_ID)
            assertTrue(gate.permits(UiWriteScope.AI_COMPOSER))
            assertTrue(requestRecovery(runtime, PrivateMessagesTaskController.TASK_ID, "OBSERVED_DETAIL_DEPARTED"))
            assertReplyWritesBlocked(gate, coordinator, UiWriteScope.AI_COMPOSER)
            val pending = requireNotNull(manager.snapshot(PrivateMessagesTaskController.TASK_ID))
            assertEquals(ChatDetailRecoveryRouteAdapter {}.routeId, pending.routeId)
            val decision = diagnostics.single { it.result == "RECOVERY_ROUTE_SELECTED" }
            assertEquals("READING_SESSION", decision.previousState)
            assertEquals(pending.routeId, decision.currentState)
            assertEquals("OBSERVED_DETAIL_DEPARTED", decision.reason)
            assertTrue(decision.inputOriginEvidence.orEmpty().contains("checkpointSaved=true"))
            val readsBeforeRecovery = port.messageReads
            port.page = original.copy(chatTitleText = "与Different Contact对话")
            observeRecovery(runtime)
            assertEquals(pending.checkpointId, manager.snapshot(PrivateMessagesTaskController.TASK_ID)?.checkpointId)
            assertEquals(0, port.navigateBackCalls)
            port.page = original
            observeRecovery(runtime)
            assertTrue(manager.snapshot(PrivateMessagesTaskController.TASK_ID) != null)
            assertEquals(readsBeforeRecovery, port.messageReads)
            assertFalse(diagnostics.any { it.result == "STRUCTURE_READ_STARTED" })
            observeRecovery(runtime)
            assertNull(manager.snapshot(PrivateMessagesTaskController.TASK_ID))
            assertTrue(port.messageReads > readsBeforeRecovery)
            assertTrue(diagnostics.any { it.result == "STRUCTURE_READ_STARTED" && it.traceId == decision.traceId })
            assertTrue(diagnostics.any { it.result == "STRUCTURE_READ_VALIDATED_SUCCESS" && it.traceId == decision.traceId })
            assertTrue(gate.permits(UiWriteScope.AI_COMPOSER))
            assertTrue(logs.any { it.contains("AI 聊天详情恢复[RECOVERY_VERIFIED]") })
            assertEquals(PrivateMessagesTaskController.TASK_ID, coordinator.currentLease()?.taskId)
            assertEquals(0, port.navigateBackCalls)
        }

        fun verifyGreetingDetailRecoveryRetainsVisit() {
            val scheduler = SharedRuntimeTestScheduler()
            val coordinator = TaskCoordinator(UiOperationOwnershipCoordinator())
            val diagnostics = mutableListOf<RunDiagnosticInput>()
            val manager = UnifiedRecoveryTransactionManager({ 0L }, onDiagnosticLog = { diagnostics.add(it) })
            val logs = ArrayList<String>()
            val port = greetingDraftTestPort().apply {
                page = chatDetailSnapshot(windowGeneration = 6L).copy(windowGeneration = 6L)
                deferNextStructureRead = true
            }
            val checkpoint = MomoSayHiTraversalCheckpointRecord(emptySet(), emptySet(), emptyMap(), false, false)
            val repository = object : MomoSayHiTraversalCheckpointRepository {
                override fun load(nowEpochMs: Long) = checkpoint
                override fun save(checkpoint: MomoSayHiTraversalCheckpointRecord) = Unit
                override fun clear() = Unit
            }
            val runtime = AiReplyObservationRuntime(
                scheduler = scheduler, sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
                chatPagePort = port, chatMessagePort = port, chatSessionManagementPort = port,
                gesturePolicy = NoOpGestureApi, taskCoordinator = coordinator,
                receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, repository), recoveryTransactionManager = manager,
                targetPackage = { "com.immomo.momo" }, isAiReplyActive = { true }, onLog = logs::add,
                inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
                fullInspectionDebounceMs = 300L, regionRefreshDebounceMs = 500L
            )
            val flow = activateGreetingTestFlow(runtime)
            val original = port.page
            readGreetingTestMessages(runtime, original)
            val binding = requireNotNull(flow.greetingChatBinding)
            val originalLease = coordinator.currentLease()
            flow.retainConfirmedGreetingSend(binding, "verified-receipt")
            requireNotNull(flow.confirmedGreetingSend).sendJournalSaved = true
            val gate = recoveryWriteGate(runtime, coordinator, ReceivedGreetingsTaskController.TASK_ID)
            assertTrue(gate.permits(UiWriteScope.VERIFIED_GREETING_COMPOSER))
            assertTrue(requestRecovery(runtime, ReceivedGreetingsTaskController.TASK_ID, "PAGE_ROUTE_CHANGED"))
            assertReplyWritesBlocked(gate, coordinator, UiWriteScope.VERIFIED_GREETING_COMPOSER)
            val pending = requireNotNull(manager.snapshot(ReceivedGreetingsTaskController.TASK_ID))
            assertEquals(ChatDetailRecoveryRouteAdapter {}.routeId, pending.routeId)
            assertEquals(binding, flow.greetingChatBinding)
            val decision = diagnostics.single { it.result == "RECOVERY_ROUTE_SELECTED" }
            assertEquals(pending.routeId, decision.currentState)
            assertEquals("PAGE_ROUTE_CHANGED", decision.reason)
            assertTrue(decision.inputOriginEvidence.orEmpty().contains("checkpointSaved=true"))
            assertFalse(flow.isActive)
            assertEquals("verified-receipt", flow.confirmedGreetingSend?.confirmationId)
            // Deliver and actually execute the retired async callback while recovery owns
            // the checkpoint. Enqueuing alone is not evidence that it was rejected.
            assertTrue(port.hasDeferredStructureRead())
            port.completeDeferredStructureRead()
            assertTrue(scheduler.hasPendingDelay(0L))
            scheduler.drainImmediateTasks()
            assertEquals(0, port.greetingDetailCompletionCalls)
            assertEquals(0, port.greetingSendJournalWrites)
            assertFalse(diagnostics.any { it.result?.startsWith("STRUCTURE_READ_VALIDATED_") == true })
            assertEquals(pending.checkpointId, manager.snapshot(ReceivedGreetingsTaskController.TASK_ID)?.checkpointId)
            // A positively recognized list may change the destination, but a
            // later return to the exact original detail must rebind again.
            port.page = original.copy(
                pageKind = ChatPageKind.NON_CHAT, activityClass = "GreetingListActivity",
                chatTitleText = null, inputFieldTarget = null, messageListTarget = null,
                windowGeneration = 7L
            )
            port.receivedGreetingsCheckpointFingerprint = "verified-greeting-list"
            observeRecovery(runtime)
            val listRoute = requireNotNull(manager.snapshot(ReceivedGreetingsTaskController.TASK_ID))
            assertEquals(ReceivedGreetingsRecoveryRouteAdapter {}.routeId, listRoute.routeId)
            assertEquals(pending.checkpointId, listRoute.checkpointId)
            port.receivedGreetingsCheckpointFingerprint = null
            port.page = original
            observeRecovery(runtime)
            val reboundRoute = requireNotNull(manager.snapshot(ReceivedGreetingsTaskController.TASK_ID))
            assertEquals(ChatDetailRecoveryRouteAdapter {}.routeId, reboundRoute.routeId)
            assertEquals(pending.checkpointId, reboundRoute.checkpointId)
            assertFalse(flow.isActive)
            port.page = original.copy(chatTitleText = "与Different Contact对话")
            observeRecovery(runtime)
            assertFalse(flow.isActive)
            assertEquals(pending.checkpointId, manager.snapshot(ReceivedGreetingsTaskController.TASK_ID)?.checkpointId)
            assertEquals(0, port.greetingDetailCompletionCalls)
            port.page = original
            observeRecovery(runtime)
            assertFalse(flow.isActive)
            assertTrue(manager.snapshot(ReceivedGreetingsTaskController.TASK_ID) != null)
            // Keep delivery deferred so the assertions observe rebind, not a later send-return callback.
            assertFalse(diagnostics.any { it.result == "STRUCTURE_READ_STARTED" })
            port.deferNextStructureRead = true
            observeRecovery(runtime)
            assertTrue(flow.isActive)
            assertNull(manager.snapshot(ReceivedGreetingsTaskController.TASK_ID))
            assertTrue(gate.permits(UiWriteScope.VERIFIED_GREETING_COMPOSER))
            val rebound = requireNotNull(flow.greetingChatBinding)
            assertEquals(binding.contactId, rebound.contactId)
            assertEquals(binding.rowKeyHash, rebound.rowKeyHash)
            assertEquals(binding.windowSessionKey, rebound.windowSessionKey)
            assertTrue(binding.visitToken != rebound.visitToken)
            assertEquals(originalLease, coordinator.currentLease())
            assertEquals("verified-receipt", flow.confirmedGreetingSend?.confirmationId)
            assertTrue(flow.confirmedGreetingSend?.sendJournalSaved == true)
            assertTrue(logs.any { it.contains("GREETING_DETAIL_RECOVERY_VERIFIED") })
            assertTrue(port.hasDeferredStructureRead())
            assertTrue(diagnostics.any { it.result == "STRUCTURE_READ_STARTED" && it.traceId == decision.traceId })
            assertFalse(diagnostics.any { it.result == "STRUCTURE_READ_VALIDATED_SUCCESS" })
            assertEquals(0, port.greetingDetailCompletionCalls)
            // Deliver the newly requested read; the existing receipt is already durable.
            // Drain the immediate callback queue, not the delayed recovery/navigation timers.
            val samplesBeforeResume = port.persistedChatSamples
            port.completeDeferredStructureRead()
            assertTrue(scheduler.hasPendingDelay(0L))
            scheduler.drainImmediateTasks()
            assertTrue("Fresh validated read missing; events=${diagnostics.map { it.result }}; logs=${logs.takeLast(12)}",
                diagnostics.any { it.result == "STRUCTURE_READ_VALIDATED_SUCCESS" && it.traceId == decision.traceId })
            assertEquals(1, diagnostics.count { it.result == "STRUCTURE_READ_VALIDATED_SUCCESS" && it.traceId == decision.traceId })
            assertEquals(samplesBeforeResume + 1, port.persistedChatSamples)
            assertEquals(1, port.greetingDetailCompletionCalls)
            assertEquals(1, port.greetingDetailSuccessfulCompletions)
            assertEquals(0, port.greetingSendJournalWrites)
        }

        /** Ordinary list-origin identity capture (not the observed-detail startup path). */
        fun verifyOwnedPrivateIdentityNavigationRetainsOriginalVisit() {
            val scheduler = SharedRuntimeTestScheduler()
            val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
            val manager = UnifiedRecoveryTransactionManager({ 0L })
            val logs = ArrayList<String>()
            val candidate = sessionCandidate(completeBoundaryEvidence = true)
            val inbox = chatDetailSnapshot().copy(
                activityClass = "com.immomo.momo.maintab.MaintabActivity",
                pageKind = ChatPageKind.CHAT_LIST, scannedNodeCount = 80,
                editableInputCount = 0, messageListCount = 0, sendActionCount = 0,
                messageRelatedViewIdCount = 0, hasChatTab = true, chatTitleText = null,
                messageListTarget = null, inputFieldTarget = null,
                chatListViewport = ScreenRect(0, 120, 720, 1480),
                chatListCandidates = listOf(candidate), windowGeneration = 1L
            )
            val detail = chatDetailSnapshot()
            val unknown = detail.copy(packageName = "", activityClass = "ProfileActivity",
                pageKind = ChatPageKind.UNKNOWN, scannedNodeCount = 0,
                messageListCount = 0, editableInputCount = 0, sendActionCount = 0,
                messageRelatedViewIdCount = 0, chatTitleText = null,
                messageListTarget = null, inputFieldTarget = null)
            val port = FakeChatPort().apply {
                sessionRunEnabled = true
                resolvedTapBounds = candidate.rowBounds
                identityCaptureOutcomeOverride = ContactIdentityCaptureOutcome.waiting(ContactIdentityCaptureRequestResult.IN_PROGRESS)
                privateIdentityNavigationPageOnRequest = unknown
                page = inbox
            }
            val runtime = AiReplyObservationRuntime(
                scheduler = scheduler, sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
                chatPagePort = port, chatMessagePort = port, chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
                gesturePolicy = object : TestGestureApi {
                    override fun execute(command: GestureIntentRequest, listener: GestureExecutionListener): GestureSubmission {
                        if (command.kind == GestureKind.TAP) port.page = detail
                        listener.onResult(GestureExecutionResult(command.id, GestureExecutionStatus.COMPLETED))
                        return GestureSubmission.ACCEPTED
                    }
                },
                taskCoordinator = tasks, recoveryTransactionManager = manager,
                targetPackage = { "com.immomo.momo" }, isAiReplyActive = { true }, onLog = logs::add,
                inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
                fullInspectionDebounceMs = 300L, regionRefreshDebounceMs = 500L
            )
            startPrivateRunFixture(runtime)
            runUntil(scheduler, 180) { port.identityCaptureRequests > 0 }
            val task = PrivateMessagesTaskController.TASK_ID
            val lease = requireNotNull(tasks.currentLease())
            assertEquals(task, lease.taskId)
            val reads = port.messageReads
            observeRecovery(runtime)
            port.page = unknown.copy(packageName = "com.immomo.momo", scannedNodeCount = 8, windowGeneration = 3L)
            observeRecovery(runtime)
            assertNull(manager.snapshot(task))
            assertEquals(lease, tasks.currentLease())
            assertEquals(reads, port.messageReads)
            assertEquals(0, port.navigateBackCalls)
            assertEquals(0, port.persistedChatSamples)
            assertTrue(logs.any { it.contains("IDENTITY_NAVIGATION_OBSERVATION_HELD task=$task") })
            assertFalse(runtime.isObservedPrivateRecoveryPending())
            assertReplyWritesBlocked(recoveryWriteGate(runtime, tasks, task, PageRuntimeLifecycle.UNCLASSIFIED),
                tasks, UiWriteScope.AI_COMPOSER)

            // A new-generation verified return must reach the original receipt consumer.
            port.privateIdentityNavigationPageOnRequest = null
            port.pendingPrivateIdentityCandidate = null
            port.pendingIdentityReturnReinspection = true
            port.identityCaptureOutcomeOverride = ContactIdentityCaptureOutcome.completed(ContactRowIdentity(
                snapshotId = "identity-profile-return", temporaryUserId = "row",
                contactId = "verified-private-contact", confidence = ContactIdentityConfidence.PLATFORM_ID_VERIFIED
            ))
            port.page = chatDetailSnapshot(windowGeneration = 2L).copy(windowGeneration = 2L)
            observeRecovery(runtime)
            assertNull(manager.snapshot(task))
            assertFalse(port.pendingIdentityReturnReinspection)
            assertTrue(port.messageReads > reads)
            assertTrue(logs.any { it.contains("IDENTITY_RETURN_CONFIRMED") })
            assertTrue(recoveryWriteGate(runtime, tasks, task).permits(UiWriteScope.AUTONOMOUS_GESTURE))
            // A stale pending transaction from a different row cannot protect this visit.
            port.pendingPrivateIdentityCandidate = sessionCandidate(rowIndex = 99, nameText = "Other")
            port.page = unknown
            observeRecovery(runtime)
            assertTrue(manager.snapshot(task) != null)
            assertReplyWritesBlocked(recoveryWriteGate(runtime, tasks, task), tasks, UiWriteScope.AI_COMPOSER)
        }

        /** Greeting profile-scroll uncertainty must not replace its original navigation. */
        fun verifyOwnedGreetingIdentityNavigationRetainsOriginalVisit() {
            val scheduler = SharedRuntimeTestScheduler()
            val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
            val manager = UnifiedRecoveryTransactionManager({ 0L })
            val logs = ArrayList<String>()
            val port = greetingDraftTestPort().apply {
                receivedGreetingsTraversalStatusValue = ReceivedGreetingsTraversalStatus.NAVIGATING
                greetingIdentityNavigationPending = true
            }
            val runtime = AiReplyObservationRuntime(
                scheduler = scheduler, sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
                chatPagePort = port, chatMessagePort = port, chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
                gesturePolicy = NoOpGestureApi, taskCoordinator = tasks, recoveryTransactionManager = manager,
                targetPackage = { "com.immomo.momo" }, isAiReplyActive = { true }, onLog = logs::add,
                inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
                fullInspectionDebounceMs = 300L, regionRefreshDebounceMs = 500L
            )
            val flow = activateGreetingTestFlow(runtime)
            val task = ReceivedGreetingsTaskController.TASK_ID
            val lease = requireNotNull(tasks.currentLease())
            val profile = port.page.copy(
                activityClass = "com.immomo.momo.personalprofile.presentation.activity.PersonalProfileActivityK",
                pageKind = ChatPageKind.NON_CHAT, chatTitleText = null,
                messageListTarget = null, inputFieldTarget = null, windowGeneration = 5L
            )
            val unknown = profile.copy(packageName = "", pageKind = ChatPageKind.UNKNOWN,
                scannedNodeCount = 0, messageListCount = 0, editableInputCount = 0,
                sendActionCount = 0, messageRelatedViewIdCount = 0)
            port.page = unknown
            observeRecovery(runtime)
            port.page = unknown.copy(packageName = "com.immomo.momo", scannedNodeCount = 8, windowGeneration = 6L)
            observeRecovery(runtime)
            port.receivedGreetingsNavigationEvidencePending = true
            port.page = profile
            observeRecovery(runtime) // no independent profile proof yet
            assertNull(manager.snapshot(task))
            assertTrue(flow.isActive)
            assertEquals(lease, tasks.currentLease())
            assertEquals(0, port.messageReads)
            assertEquals(0, port.receivedGreetingsIdleSteps)
            assertTrue(logs.any { it.contains("IDENTITY_NAVIGATION_OBSERVATION_HELD task=$task") })
            assertFalse(runtime.isReceivedGreetingsRecoveryPending())
            assertReplyWritesBlocked(recoveryWriteGate(runtime, tasks, task, PageRuntimeLifecycle.UNCLASSIFIED),
                tasks, UiWriteScope.VERIFIED_GREETING_COMPOSER)
            port.receivedGreetingsIdentityProfileProof = true
            port.page = profile
            observeRecovery(runtime)
            assertNull(manager.snapshot(task))
            assertTrue(port.receivedGreetingsIdleSteps > 0)
            assertEquals(0, port.messageReads)
            assertEquals(0, port.greetingSendJournalWrites)
            assertTrue(recoveryWriteGate(runtime, tasks, task).permits(UiWriteScope.AUTONOMOUS_GESTURE))

            // A returned list without independently verified original detail is not send permission.
            port.receivedGreetingsIdentityProfileProof = false
            port.page = profile.copy(activityClass = "NewSayHiSessionListActivity", windowGeneration = 7L)
            observeRecovery(runtime)
            assertEquals(lease, tasks.currentLease())
            assertEquals(0, port.messageReads)
            assertEquals(0, port.greetingSendJournalWrites)

            port.greetingIdentityNavigationPending = false
            port.receivedGreetingsNavigationEvidencePending = false
            port.receivedGreetingsIdentityProfileProof = false
            port.page = unknown
            observeRecovery(runtime)
            assertTrue(manager.snapshot(task) != null)
            assertReplyWritesBlocked(recoveryWriteGate(runtime, tasks, task), tasks, UiWriteScope.VERIFIED_GREETING_COMPOSER)
        }

        fun verifyPrivateOcrFailureDoesNotReturnOrCount() {
            val scheduler = SharedRuntimeTestScheduler()
            val candidate = sessionCandidate(completeBoundaryEvidence = true)
            val inbox = ChatPageSnapshot(
                packageName = "com.immomo.momo",
                activityClass = "com.immomo.momo.maintab.MaintabActivity",
                pageKind = ChatPageKind.CHAT_LIST,
                scannedNodeCount = 80,
                editableInputCount = 0,
                messageListCount = 0,
                sendActionCount = 0,
                messageRelatedViewIdCount = 0,
                hasChatTab = true,
                messageListTarget = null,
                inputFieldTarget = null,
                chatListViewport = ScreenRect(0, 120, 720, 1480),
                chatListCandidates = listOf(candidate),
                windowGeneration = 1L
            )
            val port = FakeChatPort().apply {
                sessionRunEnabled = true
                resolvedTapBounds = candidate.rowBounds
                messageReadStatuses = List(12) { MessageReadStatus.OCR_FAILED }
                page = inbox
            }
            val logs = ArrayList<String>()
            val ledger = InMemoryContactMessageLedgerRepository()
            var draftRequests = 0
            val runtime = AiReplyObservationRuntime(
                scheduler = scheduler,
                sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
                chatPagePort = port,
                chatMessagePort = port,
                chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
                gesturePolicy = object : TestGestureApi {
                    override fun execute(command: GestureIntentRequest, listener: GestureExecutionListener): GestureSubmission {
                        if (command.kind == GestureKind.TAP) port.page = chatDetailSnapshot()
                        listener.onResult(GestureExecutionResult(command.id, GestureExecutionStatus.COMPLETED))
                        return GestureSubmission.ACCEPTED
                    }
                },
                targetPackage = { "com.immomo.momo" },
                isAiReplyActive = { true },
                onLog = logs::add,
                contactMessageLedgerRepository = ledger,
                onDraftConversationObserved = { _, _, _, _ -> draftRequests++; false },
                inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
                fullInspectionDebounceMs = 300L,
                regionRefreshDebounceMs = 500L
            )
            startPrivateRunFixture(runtime)
            runUntil(scheduler, 180) { logs.any { it.contains("READ_ONLY_RECHECK_SCHEDULED") } }
            assertEquals(0, port.navigateBackCalls)
            assertEquals(0, port.persistedChatSamples)
            assertTrue(logs.any { it.contains("OCR_READ_NOT_CONFIRMED") })
            assertTrue(scheduler.hasPendingDelay(500L))
            val earlierReads = port.messageReads
            runUntil(scheduler, 160) { port.messageReads > earlierReads }
            assertTrue(port.messageReads > earlierReads)
            assertEquals(0, port.navigateBackCalls)
            // Check the business effects, not only the absence of a success log.
            assertEquals(0, draftRequests)
            assertEquals(0, ledger.loadAll().sumOf { it.confirmedTextCount })
            assertTrue(logs.none { it.contains("AI 发送成功记录") })
        }

        fun verifyGreetingQueuedReturnDoesNotConsumeSendOrReplay() {
            val scheduler = SharedRuntimeTestScheduler()
            val logs = ArrayList<String>()
            val port = greetingDraftTestPort().apply { deferGreetingReturnReceipt = true }
            var outcome = com.freedom.features.aireply.shared.reply.SendConfirmationResult.NOT_PENDING
            var consumed = 0
            val runtime = greetingRuntimeFixture(
                scheduler, port, logs, greetingDraft = { true },
                sendConfirmation = { outcome },
                consumeSendId = { consumed++; "confirmed-send-id" }
            )
            val flow = activateGreetingTestFlow(runtime)
            readGreetingTestMessages(runtime, port.page)
            runUntil(scheduler, 50) { port.persistedChatSamples == 1 }
            outcome = com.freedom.features.aireply.shared.reply.SendConfirmationResult.CONFIRMED
            val batch = requireNotNull(port.lastPersistedBatch)
            handleGreetingTestBatch(runtime, batch, port.page)
            val deliver = requireNotNull(port.pendingGreetingReturn)
            assertEquals(1, port.greetingReturnAdmissions)
            assertEquals(1, port.greetingSendJournalWrites)
            assertEquals(1, consumed)
            assertTrue(flow.confirmedGreetingSend != null)
            assertTrue(logs.none { it.contains("GREETING_RETURN_BACK_ACCEPTED") })
            handleGreetingTestBatch(runtime, batch, port.page)
            assertEquals(1, port.greetingReturnAdmissions)
            assertEquals(1, port.greetingSendJournalWrites)
            deliver(true)
            scheduler.drainImmediateTasks()
            assertEquals(1, logs.count { it.contains("GREETING_RETURN_BACK_ACCEPTED") })
            deliver(true)
            scheduler.drainImmediateTasks()
            assertEquals(1, logs.count { it.contains("GREETING_RETURN_BACK_ACCEPTED") })
            assertEquals(1, port.greetingReturnAdmissions)
        }

        fun verifyGreetingPersistenceFailureBlocksReturn() {
            val scheduler = SharedRuntimeTestScheduler()
            val logs = ArrayList<String>()
            val port = greetingDraftTestPort().apply { greetingSendJournalAccepted = false }
            var outcome = com.freedom.features.aireply.shared.reply.SendConfirmationResult.NOT_PENDING
            var consumed = 0
            val runtime = greetingRuntimeFixture(
                scheduler, port, logs, greetingDraft = { true },
                sendConfirmation = { outcome },
                consumeSendId = { consumed++; "confirmed-send-id" }
            )
            activateGreetingTestFlow(runtime)
            readGreetingTestMessages(runtime, port.page)
            runUntil(scheduler, 50) { port.persistedChatSamples == 1 }
            outcome = com.freedom.features.aireply.shared.reply.SendConfirmationResult.CONFIRMED
            val batch = requireNotNull(port.lastPersistedBatch)
            handleGreetingTestBatch(runtime, batch, port.page)
            assertEquals(1, port.greetingSendJournalWrites)
            assertEquals(0, port.greetingDetailCompletionCalls)
            assertEquals(0, port.navigateBackCalls)
            assertEquals(1, port.persistedChatSamples)
            assertTrue(logs.any { it.contains("SEND_FACT_NOT_PERSISTED") })
            port.greetingSendJournalAccepted = true
            handleGreetingTestBatch(runtime, batch, port.page)
            assertEquals(1, port.greetingDetailCompletionCalls)
            assertEquals(1, port.greetingDetailSuccessfulCompletions)
            assertEquals(2, port.persistedChatSamples)
            assertEquals(1, consumed)
            assertEquals(2, port.greetingSendJournalWrites)
        }

        fun verifyVerifiedGreetingInboxReturnCanTransferPrivateLease() {
            val scheduler = SharedRuntimeTestScheduler()
            val logs = ArrayList<String>()
            val port = greetingDraftTestPort()
            val runtime = greetingRuntimeFixture(scheduler, port, logs, greetingDraft = { true })
            val flow = activateGreetingTestFlow(runtime)
            val pairedOwner = AiReplyObservationRuntime::class.java.getDeclaredField("taskOwnership")
                .apply { isAccessible = true }.get(runtime)
            pairedOwner.javaClass.getDeclaredField("greetingsOwnershipRecheckPending").apply {
                isAccessible = true
            }.setBoolean(pairedOwner, true)

            val claim = AiReplyObservationRuntime::class.java.getDeclaredMethod(
                "claimTaskOwnership", String::class.java, String::class.java, Boolean::class.javaPrimitiveType!!
            ).apply { isAccessible = true }
            assertFalse(
                claim.invoke(
                    runtime,
                    PrivateMessagesTaskController.TASK_ID,
                    "unverified private claim remains blocked",
                    true
                ) as Boolean
            )
            assertTrue(flow.ownsTask())

            AiReplyObservationRuntime::class.java.getDeclaredMethod(
                "clearReceivedGreetingsOwnershipRecheckForVerifiedInboxReturn"
            ).apply { isAccessible = true }.invoke(runtime)

            assertTrue(
                claim.invoke(
                    runtime,
                    PrivateMessagesTaskController.TASK_ID,
                    "verified greetings inbox return",
                    true
                ) as Boolean
            )
            assertFalse(flow.ownsTask())
            assertTrue(logs.any { it.contains("VERIFIED_GREETINGS_RETURN") })
        }


    private object NoOpGestureApi : TestGestureApi {
        override fun execute(command: GestureIntentRequest, listener: GestureExecutionListener): GestureSubmission =
            GestureSubmission.ACCEPTED
    }

        private class FakeChatPort : ChatPagePort, ReceivedGreetingsPagePort, ChatMessagePort, ChatSessionManagementPort {
            var page = ChatPageSnapshot(
                packageName = "com.immomo.momo",
                activityClass = "MainActivity",
                pageKind = ChatPageKind.NON_CHAT,
                scannedNodeCount = 10,
                editableInputCount = 0,
                messageListCount = 0,
                sendActionCount = 0,
                messageRelatedViewIdCount = 0,
                hasChatTab = false,
                messageListTarget = null,
                inputFieldTarget = null
            )
            var regionResult = ChatRegionSnapshot(true, 3, 1, 1, 1, true)
            var fullInspections = 0
            var regionRefreshes = 0
            var lastRefreshInput: ChatPageSnapshot? = null
            var messageReads = 0
            var identityCaptureOutcomeOverride: ContactIdentityCaptureOutcome? = null
            var identityCaptureRequests = 0
            var privateIdentityNavigationPageOnRequest: ChatPageSnapshot? = null
            var pendingPrivateIdentityCandidate: ChatListCandidateSnapshot? = null
            var greetingIdentityNavigationPending = false
            var detailSearchViewport: ScreenRect? = null
            var detailSearchBatchOverride: ((ChatPageSnapshot) -> ChatMessageBatch?)? = null
            var observedDetailIdentityEnabled = false
            var observedIdentityNavigationPending = false
            var observedDetailTarget: ObservedPrivateChatIdentityTarget? = null
            var observedDetailReturnPending = false
            var observedDetailOutcome: ContactIdentityCaptureOutcome =
                ContactIdentityCaptureOutcome.waiting(ContactIdentityCaptureRequestResult.RETRY_LATER)
            var pendingIdentityReturnReinspection = false
            var simulateStructureThenOcr = false
            var ocrAsyncReadRequests = 0
            var deferNextOcrRead = false
            var deferNextOcrAdmission = false
            var invalidateNextOcrRead = false
            private var deferredOcrRead: Triple<ChatPageSnapshot, () -> Boolean, (ChatMessageBatch) -> Unit>? = null
            fun completeDeferredOcrRead() {
                val pending = requireNotNull(deferredOcrRead)
                deferredOcrRead = null
                if (pending.second()) pending.third(readRecentMessages(pending.first, 10))
            }
            var deferNextStructureRead = false
            private var deferredStructureRead: Triple<ChatPageSnapshot, () -> Boolean, (ChatMessageBatch) -> Unit>? = null
            fun hasDeferredStructureRead() = deferredStructureRead != null
            fun completeDeferredStructureRead() {
                val pending = requireNotNull(deferredStructureRead)
                deferredStructureRead = null
                if (pending.second()) pending.third(readRecentMessages(pending.first, 20))
            }
            var lastMessageLimit = 0
            var lastMessagePage: ChatPageSnapshot? = null
            var visualOnlyMessages = false
            var classifiedTailKind: ChatMessageRowKind? = null
            var greetingVisualDeferralCalls = 0
            var messageContentQuality = MessageContentQuality.VERIFIED
            var messageDirection = ChatMessageDirection.INCOMING
            var persistedChatSamples = 0
            var persistChatSampleResult = 1
            var throwOnPersistChatSample = false
            var lastPersistedChatSessionName: String? = "UNSET"
            var lastPersistedBatch: ChatMessageBatch? = null
            var throwOnMessageRead = false
            var messageReadStatuses: List<MessageReadStatus> = emptyList()
            var ocrDebugTextByRowIndex: Map<Int, String>? = null
            var simulateOcrWithoutDebugPayload: Boolean = false
            var inspectionPages: List<ChatPageSnapshot>? = null
            var failNextInspection = false
            var omitMessageTabPositionEvidence = false
            var provideMessageTabPositionEvidence = false
            var sessionRunEnabled = false
            var verifiedMessageWorkAreaNavigationSupported = false
            var messageWorkAreaEntryResult = true
            var messageWorkAreaEntryAttempts = 0
            var captureMessageWorkAreaGestureOutcome = false
            val messageWorkAreaOutcomeCallbacks = ArrayList<(MessageWorkAreaNavigationOutcome) -> Unit>()
            var pageAfterMessageWorkAreaEntry: ChatPageSnapshot? = null
            var resolvedTapBounds: ScreenRect? = null
            var resolvedTapBoundsSequence: List<ScreenRect?>? = null
            var resolveTapBoundsFromCandidate: Boolean = false
            var sessionSwipeViewportResults: List<ScreenRect?>? = null
            var sessionSwipeViewportResolutions = 0
            var sessionTapResolutions = 0
            var sessionListSamples = 0
            var verifiedListMetadataSamples = 0
            var supportVerifiedListMetadata = false
            var deferSessionListSample = false
            var pendingSessionListSample: ((String?) -> Unit)? = null
            var headerValidationDiagnostics = 0
            var lastHeaderValidationDiagnostic: ChatHeaderNodeDiagnostic? = null
            var lastExpectedSessionCandidate: ChatListCandidateSnapshot? = null
            var pageAfterBack: ChatPageSnapshot? = null
            var navigateBackCalls: Int = 0
            var deferPrivateReturnReceipt = false
            var pendingPrivateReturn: ((GlobalActionEvidence) -> Unit)? = null
            var deferGreetingReturnReceipt = false
            var pendingGreetingReturn: ((Boolean) -> Unit)? = null
            var greetingReturnAdmissions = 0
            var rejectBackAttempts = 0
            var backNoOpAttempts = 0
            var receivedGreetingsWorkflowEnabled: Boolean = false
            var receivedGreetingsIdleSteps: Int = 0
            var receivedGreetingsIdleStepAccepted = true
            var receivedGreetingsNavigationTaskStarts: Int = 0
            var receivedGreetingsCurrentListStartAttempts: Int = 0
            var beginCurrentListResult: Boolean = true
            var manualGreetingsArrivalStatus: ReceivedGreetingsPageArrivalStatus =
                ReceivedGreetingsPageArrivalStatus.NOT_TARGET
            var manualGreetingsArrivalObservations: Int = 0
            var manualGreetingsArrivalStatuses: List<ReceivedGreetingsPageArrivalStatus>? = null
            private var manualGreetingsArrivalIndex: Int = 0
            var receivedGreetingsPageObservations: Int = 0
            var receivedGreetingsPageObservationResult: Boolean = true
            var receivedGreetingsPriorityReturns: Int = 0
            var receivedGreetingsBackAttempts: Int = 0
            var receivedGreetingsConfirmedReturns: Int = 0
            var receivedGreetingsBackDeferred: Boolean = false
            var greetingDetailCompletionCalls = 0
            var greetingDetailSuccessfulCompletions = 0
            var greetingDetailReturnAccepted = true
            var greetingModelFailureDeferralCalls = 0
            var greetingModelFailureDeferralAccepted = true
            var greetingSendJournalAccepted = true
            var greetingSendJournalWrites = 0
            var unverifiedGreetingDetailReturnReady = false
            var receivedGreetingsTraversalStatusValue: ReceivedGreetingsTraversalStatus =
                ReceivedGreetingsTraversalStatus.UNKNOWN
            var greetingAwaitingSafeTargetEvidenceOnly = false
            var receivedGreetingsContactIdentity: ContactRowIdentity? = null
            var receivedGreetingsRowKeyHash: String? = null
            var receivedGreetingsDisplayName: String? = null
            var receivedGreetingsIdentityProfileProof = false
            var receivedGreetingsNavigationEvidencePending = false
            var greetingDetailReturnProof = false
            var receivedGreetingsCheckpointFingerprint: String? = null
            var receivedGreetingsRecoverySyncAccepted: Boolean = false
            var pageAfterReceivedGreetingsReturn: ChatPageSnapshot? = null
            val resolvedTapCandidateNames = ArrayList<String?>()

            override fun beginSessionManagement(): String? = if (sessionRunEnabled) "test-run" else null
            override fun hasPendingIdentityReturnReinspectionRequest(): Boolean = pendingIdentityReturnReinspection
            override fun consumeIdentityReturnReinspectionRequest(): Boolean =
                pendingIdentityReturnReinspection.also { pendingIdentityReturnReinspection = false }
            override fun hasPendingPrivateChatIdentityCapture(candidate: ChatListCandidateSnapshot): Boolean =
                pendingPrivateIdentityCandidate === candidate
            override fun hasPendingReceivedGreetingsIdentityNavigation(): Boolean = greetingIdentityNavigationPending

            override fun observeContactIdentityCapture(candidate: ChatListCandidateSnapshot): ContactIdentityCaptureOutcome {
                identityCaptureRequests++
                privateIdentityNavigationPageOnRequest?.let {
                    pendingPrivateIdentityCandidate = candidate
                    page = it
                }
                return identityCaptureOutcomeOverride
                    ?: super<ChatSessionManagementPort>.observeContactIdentityCapture(candidate)
            }
            override fun resolveChatDetailSearchSwipeViewport(snapshot: ChatPageSnapshot, observedListBounds: ScreenRect): ScreenRect? =
                detailSearchViewport
            override fun supportsObservedPrivateChatIdentityCapture(): Boolean = observedDetailIdentityEnabled
            override fun observeContactIdentityCapture(target: ObservedPrivateChatIdentityTarget): ContactIdentityCaptureOutcome {
                observedDetailTarget = target
                return observedDetailOutcome
            }
            override fun hasPendingObservedPrivateChatIdentityCapture(target: ObservedPrivateChatIdentityTarget): Boolean =
                observedIdentityNavigationPending && observedDetailTarget == target
            override fun hasObservedPrivateChatIdentityReturn(target: ObservedPrivateChatIdentityTarget): Boolean =
                observedDetailTarget == target && observedDetailReturnPending
            override fun consumeObservedPrivateChatIdentityReturn(target: ObservedPrivateChatIdentityTarget): Boolean =
                hasObservedPrivateChatIdentityReturn(target).also { if (it) observedDetailReturnPending = false }
            override fun cancelObservedPrivateChatIdentityCapture(target: ObservedPrivateChatIdentityTarget) {
                if (observedDetailTarget == target) {
                    observedDetailTarget = null
                    observedDetailReturnPending = false
                }
            }
            override fun finishSessionManagement(): String? = "test-run.zip"
            override fun persistVerifiedSessionListMetadata(snapshot: ChatPageSnapshot): Boolean {
                if (!supportVerifiedListMetadata) return false
                verifiedListMetadataSamples++
                sessionListSamples++
                return true
            }
            override fun captureSessionListSample(snapshot: ChatPageSnapshot, onComplete: (String?) -> Unit) {
                sessionListSamples++
                if (deferSessionListSample) pendingSessionListSample = onComplete else onComplete(null)
            }
            override fun resolveSessionTapBounds(snapshot: ChatPageSnapshot, candidate: ChatListCandidateSnapshot): ScreenRect? {
                sessionTapResolutions++
                resolvedTapCandidateNames += candidate.nameText
                val sequence = resolvedTapBoundsSequence
                return if (sequence != null) sequence.getOrNull(sessionTapResolutions - 1)
                    else if (resolveTapBoundsFromCandidate) candidate.rowBounds else resolvedTapBounds
            }
            override fun resolveSessionListSwipeViewport(snapshot: ChatPageSnapshot): ScreenRect? {
                val sequence = sessionSwipeViewportResults
                val index = sessionSwipeViewportResolutions++
                return if (sequence == null) {
                    snapshot.chatListViewport
                } else {
                    sequence.getOrNull(index) ?: if (index >= sequence.size) sequence.lastOrNull() else null
                }
            }
            override fun persistChatSample(snapshot: ChatPageSnapshot, batch: ChatMessageBatch, sessionName: String?): Int {
                persistedChatSamples++
                lastPersistedChatSessionName = sessionName
                lastPersistedBatch = batch
                check(!throwOnPersistChatSample) { "synthetic archive call failure" }
                return persistChatSampleResult
            }
            override fun persistChatHeaderValidationDiagnostic(
                snapshot: ChatPageSnapshot,
                expectedSessionName: String?,
                matched: Boolean,
                expectedCandidate: ChatListCandidateSnapshot?
            ) {
                headerValidationDiagnostics++
                lastHeaderValidationDiagnostic = snapshot.chatHeaderDiagnostic
                lastExpectedSessionCandidate = expectedCandidate
            }
            override fun navigateBackToSessionList(
                commandId: String, ownerCurrent: () -> Boolean, sourceCurrent: () -> Boolean,
                onResult: (GlobalActionEvidence) -> Unit
            ) {
                if (!deferPrivateReturnReceipt) {
                    super<ChatSessionManagementPort>.navigateBackToSessionList(commandId, ownerCurrent, sourceCurrent, onResult)
                    return
                }
                if (!ownerCurrent() || !sourceCurrent()) {
                    onResult(GlobalActionEvidence(ActionDispatchFact.NOT_DISPATCHED, "TEST_SOURCE_REVOKED"))
                    return
                }
                pendingPrivateReturn = onResult
            }
            override fun navigateBackToSessionList(): GlobalActionEvidence {
                navigateBackCalls++
                if (navigateBackCalls <= rejectBackAttempts)
                    return GlobalActionEvidence(ActionDispatchFact.NOT_DISPATCHED, "TEST_BACK_NOT_DISPATCHED")
                if (navigateBackCalls > backNoOpAttempts) pageAfterBack?.let { page = it }
                return GlobalActionEvidence(ActionDispatchFact.PLATFORM_ACCEPTED, "TEST_BACK_ACCEPTED")
            }

            override fun supportsTargetPackage(packageName: String): Boolean = packageName == "com.immomo.momo"
            override fun supportsVerifiedMessageWorkAreaNavigation(): Boolean =
                verifiedMessageWorkAreaNavigationSupported
            override fun ensureMessageWorkArea(): Boolean {
                messageWorkAreaEntryAttempts++
                if (messageWorkAreaEntryResult) pageAfterMessageWorkAreaEntry?.let { page = it }
                return messageWorkAreaEntryResult
            }
            override fun ensureMessageWorkArea(
                onGestureOutcome: (MessageWorkAreaNavigationOutcome) -> Unit
            ): Boolean {
                val accepted = ensureMessageWorkArea()
                if (accepted && captureMessageWorkAreaGestureOutcome) {
                    messageWorkAreaOutcomeCallbacks += onGestureOutcome
                }
                return accepted
            }
            override fun supportsReceivedGreetingsIdleWorkflow(): Boolean = receivedGreetingsWorkflowEnabled
            override fun beginReceivedGreetingsNavigationTask() {
                receivedGreetingsNavigationTaskStarts++
            }
            override fun performReceivedGreetingsIdleStep(): Boolean {
                receivedGreetingsIdleSteps++
                return receivedGreetingsIdleStepAccepted
            }
            override fun observeManuallyOpenedReceivedGreetingsPage(): ReceivedGreetingsPageArrivalStatus {
                manualGreetingsArrivalObservations++
                val sequence = manualGreetingsArrivalStatuses
                return sequence?.getOrNull(manualGreetingsArrivalIndex++) ?: manualGreetingsArrivalStatus
            }
            override fun beginReceivedGreetingsTaskFromCurrentList(): Boolean {
                receivedGreetingsCurrentListStartAttempts++
                return beginCurrentListResult
            }
            override fun observeReceivedGreetingsPage(): Boolean {
                receivedGreetingsPageObservations++
                return receivedGreetingsPageObservationResult
            }
            var entryNavigationPending = false
            var entryCardNavigationEvidence: String? = null
            var entryCardNavigationEvidenceProvider: (() -> String?)? = null
            override fun receivedGreetingsEntryCardNavigationEvidence(snapshot: ChatPageSnapshot): String? =
                if (snapshot.activityClass.endsWith(".NewSayHiCardActivity") && snapshot.pageKind == ChatPageKind.NON_CHAT &&
                    snapshot.packageName == "com.immomo.momo") {
                    val provider = entryCardNavigationEvidenceProvider
                    if (provider == null) entryCardNavigationEvidence else provider()
                } else null
            override fun isReceivedGreetingsUnverifiedDetailReturnReady(snapshot: ChatPageSnapshot): Boolean =
                unverifiedGreetingDetailReturnReady && snapshot.pageKind == ChatPageKind.CHAT_DETAIL_CANDIDATE &&
                    snapshot.packageName == page.packageName && snapshot.windowGeneration == page.windowGeneration

            override fun isReceivedGreetingsEntryNavigationPending(): Boolean = entryNavigationPending
            override fun receivedGreetingsTraversalStatus(): ReceivedGreetingsTraversalStatus =
                receivedGreetingsTraversalStatusValue
            override fun isReceivedGreetingsWaitingForSafeTargetEvidence(): Boolean =
                greetingAwaitingSafeTargetEvidenceOnly
            override fun receivedGreetingsCurrentContactIdentity(): ContactRowIdentity? =
                receivedGreetingsContactIdentity
            override fun receivedGreetingsCurrentRowKeyHash(): String? = receivedGreetingsRowKeyHash
            override fun receivedGreetingsCurrentDisplayName(): String? = receivedGreetingsDisplayName
            override fun persistReceivedGreetingConfirmedSend(confirmationId: String): Boolean {
                greetingSendJournalWrites++
                return greetingSendJournalAccepted && confirmationId.isNotBlank()
            }
            override fun deferReceivedGreetingAfterUnreadableContent(): Boolean {
                greetingVisualDeferralCalls++
                return greetingDetailReturnAccepted
            }
            override fun deferReceivedGreetingAfterModelFailure(): Boolean {
                greetingModelFailureDeferralCalls++
                return greetingModelFailureDeferralAccepted && greetingDetailReturnAccepted
            }
            override fun completeReceivedGreetingDetailInspection(
                success: Boolean, ownerCurrent: () -> Boolean, sourceCurrent: () -> Boolean,
                onResult: (Boolean) -> Unit
            ): Boolean {
                if (!deferGreetingReturnReceipt) return super<ReceivedGreetingsPagePort>.completeReceivedGreetingDetailInspection(
                    success, ownerCurrent, sourceCurrent, onResult)
                if (!ownerCurrent() || !sourceCurrent()) return false
                greetingReturnAdmissions++
                pendingGreetingReturn = onResult
                return true
            }
            override fun completeReceivedGreetingDetailInspection(success: Boolean): Boolean {
                greetingDetailCompletionCalls++
                if (!greetingDetailReturnAccepted) return false
                if (success) greetingDetailSuccessfulCompletions++
                return true
            }
            override fun isReceivedGreetingsNavigationAwaitingPageEvidence(snapshot: ChatPageSnapshot): Boolean =
                receivedGreetingsNavigationEvidencePending &&
                    snapshot.packageName == "com.immomo.momo" &&
                    (snapshot.pageKind == ChatPageKind.NON_CHAT || snapshot.pageKind == ChatPageKind.UNKNOWN ||
                        snapshot.pageKind == ChatPageKind.CHAT_DETAIL_CANDIDATE)
            override fun isReceivedGreetingsIdentityProfileNavigationActive(snapshot: ChatPageSnapshot): Boolean =
                receivedGreetingsIdentityProfileProof &&
                    snapshot.packageName == "com.immomo.momo" &&
                    snapshot.activityClass == "com.immomo.momo.personalprofile.presentation.activity.PersonalProfileActivityK" &&
                    snapshot.pageKind == ChatPageKind.NON_CHAT
            override fun isReceivedGreetingsDetailReturnNavigationActive(source: ChatPageSnapshot): Boolean =
                greetingDetailReturnProof && greetingDetailCompletionCalls > 0 &&
                    source.pageKind == ChatPageKind.CHAT_DETAIL_CANDIDATE
            override fun receivedGreetingsRecoveryFingerprint(): String? =
                receivedGreetingsCheckpointFingerprint
            override fun receivedGreetingsCompletionReturnSourceFingerprint(): String? =
                receivedGreetingsCheckpointFingerprint ?: page.takeIf {
                    it.pageKind == ChatPageKind.NON_CHAT &&
                        it.activityClass.contains("NewSayHi")
                }?.let { "test-greeting-source:${it.windowGeneration}" }
            override fun synchronizeReceivedGreetingsRecoveryConfirmation(): Boolean =
                receivedGreetingsRecoverySyncAccepted
            override fun returnFromReceivedGreetingsForPriorityCheck(): ReceivedGreetingsBackResult {
                receivedGreetingsBackAttempts++
                if (receivedGreetingsBackDeferred) return ReceivedGreetingsBackResult.GESTURE_IN_FLIGHT
                if (receivedGreetingsPriorityReturns > receivedGreetingsConfirmedReturns) {
                    return ReceivedGreetingsBackResult.WAITING_FOR_PAGE_CONFIRMATION
                }
                receivedGreetingsPriorityReturns++
                pageAfterReceivedGreetingsReturn?.let { page = it }
                return ReceivedGreetingsBackResult.BACK_SUBMITTED
            }
            var greetingVerifiedReturnReceipts: List<String> = emptyList()
            override fun consumeReceivedGreetingsVerifiedReturnReceipts(): List<String> =
                greetingVerifiedReturnReceipts.also { greetingVerifiedReturnReceipts = emptyList() }
            var lastGreetingsReturnPreservedTraversal = false
            var greetingReturnConfirmationAccepted = true
            var greetingReturnConfirmationAttempts = 0
            override fun confirmReceivedGreetingsCompletionReturn(preserveTraversal: Boolean): Boolean {
                greetingReturnConfirmationAttempts++
                if (!greetingReturnConfirmationAccepted) return false
                lastGreetingsReturnPreservedTraversal = preserveTraversal
                receivedGreetingsConfirmedReturns++
                return true
            }

            override fun inspectChatPage(): ChatPageSnapshot {
                fullInspections++
                if (failNextInspection) {
                    failNextInspection = false
                    error("test transient page inspection failure")
                }
                val snapshot = inspectionPages?.getOrNull(fullInspections - 1) ?: page
                if (!provideMessageTabPositionEvidence || omitMessageTabPositionEvidence ||
                    !snapshot.hasChatTab ||
                    snapshot.sessionListNavigationTarget != null
                ) return snapshot
                // The synthetic Message-tab anchor must belong to the exact same Android window
                // as the freshly extracted inbox row. Never invent a second window identity here.
                val navigationWindow = snapshot.chatListCandidates.firstOrNull()?.rowTarget?.window
                    ?: snapshot.messageListTarget?.window
                    ?: snapshot.inputFieldTarget?.window
                    ?: return snapshot
                return snapshot.copy(
                    screenBounds = snapshot.screenBounds ?: ScreenRect(0, 0, 720, 1600),
                    sessionListNavigationTarget = SessionListNavigationTarget(
                        nodeTarget = NodeTarget(
                            window = navigationWindow,
                            path = NodePath(listOf(0, 2, 1)),
                            expectedViewId = "com.immomo.momo:id/maintab_layout_chat",
                            expectedClassName = "android.widget.FrameLayout"
                        ),
                        bounds = ScreenRect(288, 1486, 432, 1600)
                    )
                )
            }

            override fun refreshKnownChatRegions(previous: ChatPageSnapshot): ChatRegionSnapshot {
                regionRefreshes++
                lastRefreshInput = previous
                return regionResult
            }

            override fun readRecentMessagesStructureAsync(
                page: ChatPageSnapshot,
                limit: Int,
                onResult: (ChatMessageBatch) -> Unit
            ) {
                if (deferNextStructureRead) {
                    deferNextStructureRead = false
                    deferredStructureRead = Triple(page, { true }, onResult)
                } else if (simulateStructureThenOcr) {
                    // Emulate Momo's pre-identity structure phase: OCR targets exist,
                    // but the screenshot/recognizer must not be invoked yet.
                    onResult(readRecentMessages(page, limit).copy(
                        ocrAttempted = false,
                        ocrRecognizedTargetCount = 0,
                        ocrFailedTargetCount = 0,
                        ocrDebugTextByRowIndex = null
                    ))
                } else {
                    onResult(readRecentMessages(page, limit).copy(
                        ocrAttempted = false,
                        ocrAttemptedTargetCount = 0,
                        ocrRecognizedTargetCount = 0,
                        ocrFailedTargetCount = 0,
                        ocrSampleTextByRowIndex = emptyMap(),
                        ocrDebugTextByRowIndex = null,
                        ocrTokensByRowIndex = emptyMap(),
                        ocrTextProjectionsByRowIndex = emptyMap()
                    ))
                }
            }

            override fun readRecentMessagesAsync(
                page: ChatPageSnapshot,
                limit: Int,
                onResult: (ChatMessageBatch) -> Unit
            ) = readRecentMessagesWithValidity(page, limit, { true }, onResult)

            private fun readRecentMessagesWithValidity(
                page: ChatPageSnapshot,
                limit: Int,
                isRequestCurrent: () -> Boolean,
                onResult: (ChatMessageBatch) -> Unit
            ) {
                if (!isRequestCurrent()) return
                ocrAsyncReadRequests++
                if (invalidateNextOcrRead) {
                    invalidateNextOcrRead = false
                    onResult(readRecentMessages(page, limit).copy(
                        status = MessageReadStatus.WINDOW_STALE,
                        windowSessionKey = null, messages = emptyList(),
                        ocrAttempted = false, ocrTargets = emptyList(),
                        messageListUnavailableReason = "OCR_READ_INVALIDATED",
                        ocrDebugTextByRowIndex = null
                    ))
                } else if (deferNextOcrAdmission) {
                    deferNextOcrAdmission = false
                    onResult(readRecentMessages(page, limit).copy(
                        ocrAdmissionDeferred = true, ocrAttempted = false,
                        ocrAttemptedTargetCount = 0, ocrRecognizedTargetCount = 0, ocrFailedTargetCount = 0,
                        messages = emptyList(), ocrDebugTextByRowIndex = null
                    ))
                } else if (deferNextOcrRead) {
                    deferNextOcrRead = false
                    deferredOcrRead = Triple(page, isRequestCurrent, onResult)
                } else {
                    onResult(readRecentMessages(page, limit))
                }
            }

            override fun readRecentMessagesAsync(
                page: ChatPageSnapshot,
                limit: Int,
                isRequestCurrent: () -> Boolean,
                onResult: (ChatMessageBatch) -> Unit
            ) {
                readRecentMessagesWithValidity(page, limit, isRequestCurrent, onResult)
            }

            override fun readRecentMessagesForSendConfirmationAsync(
                page: ChatPageSnapshot,
                limit: Int,
                isRequestCurrent: () -> Boolean,
                confirmedBaselineObservationId: String?,
                onResult: (ChatMessageBatch) -> Unit
            ) {
                if (isRequestCurrent()) readRecentMessagesAsync(page, limit, isRequestCurrent, onResult)
            }

            override fun readRecentMessages(page: ChatPageSnapshot, limit: Int): ChatMessageBatch {
                messageReads++
                lastMessagePage = page
                lastMessageLimit = limit
                check(!throwOnMessageRead) { "test adapter failure" }
                detailSearchBatchOverride?.invoke(page)?.let { return it }
                val message = ChatMessage(
                    id = "fake-message-id",
                    direction = messageDirection,
                    type = if (visualOnlyMessages) ChatMessageType.UNKNOWN else ChatMessageType.TEXT,
                    content = if (visualOnlyMessages) null else "PRIVATE_CHAT_BODY_SENTINEL",
                    bounds = ScreenRect(10, 20, 300, 80),
                    directionEvidence = DirectionEvidence.BUBBLE_GEOMETRY,
                    contentQuality = if (visualOnlyMessages) MessageContentQuality.AMBIGUOUS else messageContentQuality,
                    observationRowIndex = if (visualOnlyMessages || classifiedTailKind != null) 1 else null
                )
                return ChatMessageBatch(
                    status = messageReadStatuses.getOrNull(messageReads - 1) ?: MessageReadStatus.SUCCESS,
                    windowSessionKey = page.messageListTarget?.window?.let { window ->
                        page.conversationIdentityKey()?.let { conversation ->
                            "${window.packageName}|${window.windowId}|${window.generation}|conversation=$conversation"
                        }
                    },
                    messages = if (messageReadStatuses.getOrNull(messageReads - 1) ==
                        MessageReadStatus.MESSAGE_LIST_UNAVAILABLE
                    ) emptyList() else listOf(message),
                    scannedRowCount = 3,
                    candidateRowCount = 1,
                    truncated = false,
                    capturedAtMillis = if (visualOnlyMessages) messageReads.toLong() else 1L,
                    completeTailRowBounds = if (visualOnlyMessages) message.bounds else null,
                    ocrTargets = if (ocrDebugTextByRowIndex == null && !simulateOcrWithoutDebugPayload) emptyList() else listOf(
                        ChatMessageOcrTarget(
                            rowIndex = 1,
                            rowBounds = ScreenRect(10, 20, 300, 80),
                            bodyBounds = ScreenRect(20, 25, 280, 70),
                            bubbleBounds = ScreenRect(10, 20, 300, 80),
                            avatarBounds = ScreenRect(10, 20, 50, 60)
                        )
                    ),
                    ocrAttempted = ocrDebugTextByRowIndex != null || simulateOcrWithoutDebugPayload,
                    ocrRecognizedTargetCount = ocrDebugTextByRowIndex?.values?.count(String::isNotBlank) ?: 0,
                    ocrFailedTargetCount = if (ocrDebugTextByRowIndex == null && !simulateOcrWithoutDebugPayload) 0 else {
                        (1 - (ocrDebugTextByRowIndex?.values?.count(String::isNotBlank) ?: 0)).coerceAtLeast(0)
                    },
                    ocrDebugTextByRowIndex = ocrDebugTextByRowIndex,
                    rowClassifications = classifiedTailKind?.let { kind ->
                        listOf(
                            ChatMessageRowClassification(1, message.bounds, ChatMessageRowKind.CHAT_MESSAGE,
                                ChatMessageRowReason.FORMAL_MESSAGE_BODY),
                            ChatMessageRowClassification(2, ScreenRect(10, 90, 300, 150), kind,
                                if (kind == ChatMessageRowKind.NON_MESSAGE) ChatMessageRowReason.NO_CHAT_MESSAGE_OWNERSHIP
                                else ChatMessageRowReason.UNRECOGNIZED_STRUCTURE)
                        )
                    }.orEmpty()
                )
            }
        }

        /** Deliver ready async callbacks in FIFO order; never advance a delayed timer. */
        private fun SharedRuntimeTestScheduler.drainImmediateTasks() {
            var remaining = 32
            while (hasPendingDelay(0L) && remaining-- > 0) {
                runNextWithDelay(0L)
            }
            assertFalse("Immediate callback queue did not quiesce", hasPendingDelay(0L))
        }

        fun verifyLateOcrCannotCloseFreshRead() {
            val scheduler = CoordinatorFakeScheduler()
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

        private fun coordinator(
            scheduler: CoordinatorFakeScheduler = CoordinatorFakeScheduler(),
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



        private class CoordinatorFakeScheduler : TaskScheduler {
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

            fun runNext(delayMillis: Long) {
                val entry = entries.firstOrNull { !it.cancelled && it.delayMillis == delayMillis }
                    ?: error("No pending scheduled task with delay=$delayMillis; pending=${pendingDelays()}")
                entry.cancelled = true
                entry.callback()
            }
        }

}

private val searchListBounds = ScreenRect(0, 293, 720, 1359)

// Redacted row projection of page_009.json from the actual device archive
// Freedom-运行诊断与会话采集-20261129-005655-499.zip.
// SHA256 7a6c166f73caff925104ba56d261d8421cd04092f599f10c61acb941b5da5a0e.
// All four roots are non-message structures; no left avatar/formal body is exposed.

internal fun cardOnlySearchBatch(key: String = "fixture-window"): ChatMessageBatch {
    val raw = listOf(ScreenRect(0, 293, 720, 304), ScreenRect(0, 304, 720, 989),
        ScreenRect(0, 989, 720, 1060), ScreenRect(0, 1060, 720, 1359))
    return ChatMessageBatch(MessageReadStatus.MESSAGE_ROWS_UNRECOGNIZED, key, emptyList(),
        4, 0, false, 1L, coordinateListBounds = searchListBounds,
        rowClassifications = raw.mapIndexed { i, bounds ->
            ChatMessageRowClassification(i, bounds, ChatMessageRowKind.NON_MESSAGE,
                ChatMessageRowReason.NO_CHAT_MESSAGE_OWNERSHIP)
        })
}
