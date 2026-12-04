package com.freedom.features.aireply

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
    fun m01e2RecoveredCardOnlyDetailSearchesBeforeIdentityAndNeverAdmitsBusiness() =
        GoldenRuntimeFailureInjections.m01e2RecoveredCardOnlyDetailSearchesBeforeIdentityAndNeverAdmitsBusiness(::cardOnlySearchBatch, searchListBounds)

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
        val owner = AiReplyTaskOwnership(TaskCoordinator(UiOperationOwnershipCoordinator()), { 1L }, {})
        owner.retainPrivateQuotaReceipt("private-a", "contact-a")
        owner.markPrivateQuotaReturnReady("different")
        assertFalse(owner.privateQuotaReturnReady)
        owner.markPrivateQuotaReturnReady("private-a")
        owner.retainPrivateQuotaReceipt("different", "other-contact")
        owner.discardUnreadyPrivateQuotaReceipt()
        assertTrue(owner.privateQuotaReturnReady)
        assertEquals("private-a", owner.pendingPrivateQuotaReceipt)
        assertEquals("contact-a", owner.pendingPrivateQuotaParticipantKey)
        val privateQuota = owner.privateSliceQuota
        val greetingsQuota = owner.greetingSliceQuota
        assertTrue(privateQuota.record("private-a", "contact-a"))
        assertFalse(privateQuota.record("private-a", "contact-b"))
        assertFalse(privateQuota.record("private-b", "contact-a"))
        assertTrue(privateQuota.record("private-c", "contact-b"))
        assertTrue(privateQuota.reached)
        assertEquals(2, privateQuota.completed)
        assertEquals(0, greetingsQuota.completed)
        privateQuota.finishSlice()
        assertTrue(greetingsQuota.record("greeting-a", "contact-g"))
        assertTrue(greetingsQuota.record("greeting-b", "contact-h"))
        assertTrue(greetingsQuota.reached)
        greetingsQuota.finishSlice()
        assertFalse(privateQuota.record("private-a", "contact-a"))
        assertFalse(greetingsQuota.record("greeting-a", "contact-g"))
        assertTrue(privateQuota.record("private-d", "contact-a"))
        assertTrue(privateQuota.record("private-e", "contact-b"))
        assertTrue(privateQuota.reached)
        owner.resetPairedRun()
        assertEquals(0, privateQuota.completed)
        assertEquals(0, greetingsQuota.completed)
        assertNull(owner.pendingPrivateQuotaReceipt)
        assertTrue(privateQuota.record("private-a", "contact-a"))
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
        GoldenRuntimeFailureInjections.verifyOwnedPrivateIdentityNavigationRetainsOriginalVisit()
        GoldenRuntimeFailureInjections.verifyPrivateBoundDetailRecoveryIgnoresReasonSpelling()
        GoldenRuntimeFailureInjections.verifyUnboundPrivateRecoveryVetoesFinalWrites()
        GoldenRuntimeFailureInjections.verifyDraftChunkRecovery(PrivateMessagesTaskController.TASK_ID)
        GoldenRuntimeFailureInjections.verifyLateOcrCannotCloseFreshRead()
        GoldenRuntimeFailureInjections.verifyPrivateOcrFailureDoesNotReturnOrCount()
        GoldenRuntimeFailureInjections.verifyVerifiedGreetingInboxReturnCanTransferPrivateLease()
        verifyPrivateCheckpointContextAndLedgerContracts()
        verifyHistoricalMemoryCompensation()
        verifyInterruptedTapAndTerminalReturnMemory()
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
            checkpointLastSuccessfulTaskId = confirmedReceipt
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
            checkpointLastSuccessfulTaskId = "durable-receipt"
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
            val coordinator = coordinator(SharedMessageReadScheduler(), SharedTestMessagePort(), inspect = { snapshot("chat") })
            coordinator.deferredSendProofRetryAttempt = 3
            coordinator.renewVisit()
            coordinator.invalidateMessageReadTransaction()
            coordinator.cancelMessageReadRetry()
            assertEquals(3, coordinator.deferredSendProofRetryAttempt)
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
            preload.prepare(a, "same-title")
            assertSame(historyB, preload.consume(b, "same-title"))
            assertEquals(listOf(a.contactId, b.contactId), reads)
            assertSame(historyA, preload.consume(a, "same-title"))
            assertEquals(listOf(a.contactId, b.contactId, a.contactId), reads)
            assertTrue(logs.any { it.contains("预加载联系人已变化") })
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
            preload.prepare(a, null)
            assertNull(preload.consume(b, null))
            assertEquals(2, reads)
            assertSame(historyA, preload.consume(a, null))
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
                    override fun sendDraft(target: ChatDraftInputTarget, expectedText: String): ChatDraftInputResult {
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
                override fun sendDraft(target: ChatDraftInputTarget, expectedText: String): ChatDraftInputResult {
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
                override fun sendDraft(target: ChatDraftInputTarget, expectedText: String): ChatDraftInputResult {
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
                capturePrivatePreSendOutgoingKeys = { capturedPrivateOutgoingKeys })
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
                override fun sendDraft(target: ChatDraftInputTarget, expectedText: String): ChatDraftInputResult {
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
                override fun sendDraft(target: ChatDraftInputTarget, expectedText: String): ChatDraftInputResult {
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
                receivedGreetingsCheckpointRepository = greetingCheckpointRepository,
                isSendControlRecoveryPending = sendControlRecoveryPending,
                foregroundQuietRemainingMs = foregroundQuietRemainingMs
            )
            runtime.scheduleInitialObservation()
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
            runtime.scheduleInitialObservation()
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
            executor.checkpointNextCursorKey = "retained-offscreen"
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
            runUntil(fixture.scheduler, 40) { owner.greetingSliceQuota.completed >= 1 }
            assertTrue(fixture.logs.any { it.contains("PAIRED_QUOTA[COUNT] task=GREETINGS;completed=1/2") })
            assertEquals(1, owner.greetingSliceQuota.completed)
            assertEquals("AI_REPLY_RECEIVED_GREETINGS", fixture.ownership.activeTaskId())
            assertEquals(0, port.receivedGreetingsPriorityReturns)
            val idleStepsBefore = port.receivedGreetingsIdleSteps
            runUntilShortestDelay(fixture.scheduler, 40) { port.receivedGreetingsIdleSteps > idleStepsBefore }
            assertEquals(1, owner.greetingSliceQuota.completed)
            assertEquals(0, port.receivedGreetingsPriorityReturns)
            port.greetingVerifiedReturnReceipts = listOf("greeting-a", "greeting-b")
            runUntil(fixture.scheduler, 40) { fixture.ownership.activeTaskId() == "AI_REPLY_PRIVATE_MESSAGES" }
            assertTrue(fixture.logs.any { it.contains("跨任务交接[PRIVATE_LEASE_TRANSFERRED]") })
            assertEquals("AI_REPLY_PRIVATE_MESSAGES", fixture.ownership.activeTaskId())
            assertEquals(0, owner.greetingSliceQuota.completed)
            assertEquals(0, owner.privateSliceQuota.completed)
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
            assertEquals(0, owner.privateSliceQuota.completed)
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

        fun m01e2RecoveredCardOnlyDetailSearchesBeforeIdentityAndNeverAdmitsBusiness(cardBatch: (String) -> ChatMessageBatch, listBounds: ScreenRect) {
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
            fixture.port.page = chatDetailSnapshot()
            fixture.runtime.schedule(event(AccessibilityEventType.WINDOW_STATE_CHANGED))
            runUntilShortestDelay(fixture.scheduler, 80) {
                fixture.latestRequest()?.id?.startsWith("private-detail-search-") == true
            }
            val search = requireNotNull(fixture.latestRequest())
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
            assertEquals(2, fixture.dispatchedGestures())
            assertEquals(0, fixture.port.ocrAsyncReadRequests)
            assertEquals(0, fixture.port.persistedChatSamples)
            assertFalse(fixture.logs.any { it.contains("OBSERVED_PRIVATE_BUSINESS_ADMITTED") })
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
            sendConfirmation: () -> com.freedom.features.aireply.ai.SendConfirmationResult = {
                com.freedom.features.aireply.ai.SendConfirmationResult.NOT_PENDING
            },
            consumeSendId: () -> String? = { null },
            sendConfirmationPending: () -> Boolean = { false },
            preSendModelFailureVerifier: (
                com.freedom.features.aireply.ai.AiReplyPreSendModelFailure, ChatPageSnapshot
            ) -> Boolean = { _, _ -> false },
            modelFailureDeferred: (com.freedom.features.aireply.ai.AiReplyPreSendModelFailure) -> Unit = {}
        ): AiReplyObservationRuntime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            gesturePolicy = NoOpGestureApi,
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = logs::add,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L,
            onGreetingDraftConversationObserved = { batch, _, _, _, _ -> greetingDraft(batch) },
            onSendTransaction = { _, _ ->
                val result = sendConfirmation()
                com.freedom.features.aireply.ai.ReplySendTransactionOutcome(
                    status = result,
                    finalSendConfirmationId = if (result == com.freedom.features.aireply.ai.SendConfirmationResult.CONFIRMED) {
                        consumeSendId()
                    } else null
                )
            },
            isSendConfirmationPending = sendConfirmationPending,
            verifyGreetingPreSendModelFailure = preSendModelFailureVerifier,
            onGreetingModelFailureDeferred = modelFailureDeferred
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
        fun verifyDiagnosticEvidenceOverflowDoesNotBlockPrivateDetail() {
            val scheduler = SharedRuntimeTestScheduler()
            val coordinator = TaskCoordinator(UiOperationOwnershipCoordinator())
            val logs = ArrayList<String>()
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
                gesturePolicy = NoOpGestureApi,
                taskCoordinator = coordinator,
                targetPackage = { "com.immomo.momo" },
                isAiReplyActive = { true },
                onLog = logs::add,
                inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
                fullInspectionDebounceMs = 300L,
                regionRefreshDebounceMs = 500L
            )
            assertTrue(runtime.preparePageSelectedStartup(PrivateMessagesTaskController.TASK_ID))
            val gate = AiReplyObservationRuntime::class.java.getDeclaredMethod(
                "handlePrivateStartupDetailOwnership",
                ObservationResult::class.java, ChatPageSnapshot::class.java, String::class.java
            ).apply { isAccessible = true }
            val route = ChatDetailRecoveryRouteAdapter {}.routeId
            val semantics = AiReplyPageObservationSemantics()
            val overflow = chatDetailSnapshot(windowGeneration = 4L).copy(
                windowGeneration = 4L,
                nodeTreeProbeVisitedNodeCount = 188,
                nodeTreeProbeTruncated = true,
                nodeTreeProbeWalkTruncated = false,
                nodeTreeProbeEvidenceTruncated = true
            )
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
                assertNull(coordinator.currentLease())
                assertTrue(logs.none { it.contains("OBSERVED_PRIVATE_CHAT_BOUND") })
                assertEquals(0, port.messageReads)
                assertEquals(0, port.navigateBackCalls)
            }
            assertNull(ObservedPrivateChatIdentityTarget(incomplete, 0L, "visit").sourceWindow())
            assertNull(ObservedPrivateChatIdentityTarget(legacyIncomplete, 0L, "visit").sourceWindow())
            observe(legacyIncomplete)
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
            // Admission establishes only the observed target, not permission to reply or count.
            assertEquals(0, port.messageReads)
            assertEquals(0, port.navigateBackCalls)
        }

        private fun requestRecovery(runtime: AiReplyObservationRuntime, taskId: String, reason: String) =
            AiReplyObservationRuntime::class.java.getDeclaredMethod(
                "requestUnifiedPauseAndCheckpoint", String::class.java, String::class.java
            ).apply { isAccessible = true }.invoke(runtime, taskId, reason) as Boolean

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
                        override fun sendDraft(target: ChatDraftInputTarget, expectedText: String): ChatDraftInputResult {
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
                    capturePrivatePreSendOutgoingKeys = { emptySet() },
                    captureGreetingPreSendOutgoingKeys = { emptySet() }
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
            for (scope in listOf(composer, UiWriteScope.VERIFIED_AI_BACK,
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
                gesturePolicy = NoOpGestureApi, taskCoordinator = tasks,
                targetPackage = { "com.immomo.momo" }, isAiReplyActive = { true }, onLog = {},
                inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
                fullInspectionDebounceMs = 300L, regionRefreshDebounceMs = 500L
            )
            runtime.scheduleInitialObservation()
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
                gesturePolicy = NoOpGestureApi, taskCoordinator = coordinator,
                recoveryTransactionManager = manager, targetPackage = { "com.immomo.momo" },
                isAiReplyActive = { true }, onLog = logs::add,
                inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
                fullInspectionDebounceMs = 300L, regionRefreshDebounceMs = 500L
            )
            assertTrue(runtime.preparePageSelectedStartup(PrivateMessagesTaskController.TASK_ID))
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
                receivedGreetingsCheckpointRepository = repository, recoveryTransactionManager = manager,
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
            runtime.scheduleInitialObservation()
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
            assertTrue(recoveryWriteGate(runtime, tasks, task).permits(UiWriteScope.VERIFIED_AI_BACK))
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
            assertTrue(recoveryWriteGate(runtime, tasks, task).permits(UiWriteScope.VERIFIED_AI_BACK))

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
            runtime.scheduleInitialObservation()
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

        fun verifyGreetingPersistenceFailureBlocksReturn() {
            val scheduler = SharedRuntimeTestScheduler()
            val logs = ArrayList<String>()
            val port = greetingDraftTestPort().apply { greetingSendJournalAccepted = false }
            var outcome = com.freedom.features.aireply.ai.SendConfirmationResult.NOT_PENDING
            var consumed = 0
            val runtime = greetingRuntimeFixture(
                scheduler, port, logs, greetingDraft = { true },
                sendConfirmation = { outcome },
                consumeSendId = { consumed++; "confirmed-send-id" }
            )
            activateGreetingTestFlow(runtime)
            readGreetingTestMessages(runtime, port.page)
            runUntil(scheduler, 50) { port.persistedChatSamples == 1 }
            outcome = com.freedom.features.aireply.ai.SendConfirmationResult.CONFIRMED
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
            AiReplyObservationRuntime::class.java.getDeclaredField("receivedGreetingsOwnershipRecheckPending").apply {
                isAccessible = true
            }.setBoolean(runtime, true)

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

        private class FakeChatPort : ChatPagePort, ChatMessagePort, ChatSessionManagementPort {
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
            private var deferredOcrRead: Pair<ChatPageSnapshot, (ChatMessageBatch) -> Unit>? = null
            fun completeDeferredOcrRead() {
                val pending = requireNotNull(deferredOcrRead)
                deferredOcrRead = null
                pending.second(readRecentMessages(pending.first, 10))
            }
            var deferNextStructureRead = false
            private var deferredStructureRead: Pair<ChatPageSnapshot, (ChatMessageBatch) -> Unit>? = null
            fun hasDeferredStructureRead() = deferredStructureRead != null
            fun completeDeferredStructureRead() {
                val pending = requireNotNull(deferredStructureRead)
                deferredStructureRead = null
                pending.second(readRecentMessages(pending.first, 20))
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
                    deferredStructureRead = page to onResult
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
                    super<ChatMessagePort>.readRecentMessagesStructureAsync(page, limit, onResult)
                }
            }

            override fun readRecentMessagesAsync(
                page: ChatPageSnapshot,
                limit: Int,
                onResult: (ChatMessageBatch) -> Unit
            ) {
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
                    deferredOcrRead = page to onResult
                } else {
                    onResult(readRecentMessages(page, limit))
                }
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
