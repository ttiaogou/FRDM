package com.freedom.features.aireply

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

    private val searchListBounds = ScreenRect(0, 293, 720, 1359)

    // Redacted row projection of page_009.json from the actual device archive
    // Freedom-运行诊断与会话采集-20261129-005655-499.zip.
    // SHA256 7a6c166f73caff925104ba56d261d8421cd04092f599f10c61acb941b5da5a0e.
    // All four roots are non-message structures; no left avatar/formal body is exposed.
    private fun cardOnlySearchBatch(key: String = "fixture-window"): ChatMessageBatch {
        val raw = listOf(ScreenRect(0, 293, 720, 304), ScreenRect(0, 304, 720, 989),
            ScreenRect(0, 989, 720, 1060), ScreenRect(0, 1060, 720, 1359))
        return ChatMessageBatch(MessageReadStatus.MESSAGE_ROWS_UNRECOGNIZED, key, emptyList(),
            4, 0, false, 1L, coordinateListBounds = searchListBounds,
            rowClassifications = raw.mapIndexed { i, bounds ->
                ChatMessageRowClassification(i, bounds, ChatMessageRowKind.NON_MESSAGE,
                    ChatMessageRowReason.NO_CHAT_MESSAGE_OWNERSHIP)
            })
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
        val closure = mutableListOf<String>()
        assertTrue(restored.isRestoredViewportCompatible(snapshot))
        assertTrue(restored.hasRestoredViewportContinuity(snapshot))
        val restoredResult = restored.evaluateListSnapshot(snapshot, false, 2)
        assertEquals(null, restoredResult.unreadAdmissionDecision)
        assertEquals(SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP, restored.phase)
        assertEquals(setOf(key(completed)), restored.attemptedSessionKeys)
        assertEquals(confirmedReceipt, restored.checkpointLastSuccessfulTaskId)
        assertFalse(restored.scanContinuityRecoveryPending)
        closure += "READ:${restored.evaluateListSnapshot(snapshot, false, 2).nextCandidate?.nameText}"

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
        closure += "REPLY_CONTEXT:${draftContext.messages.single().content}"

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
        closure += "SEND:CONFIRMED"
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
        closure += "MEDIA:${mediaRepository.loadAll().single().imageStatus}"
        closure += "RETURN:${restored.completeCurrentUnfinishedSession()}"

        val quota = AiReplyTaskSliceQuota()
        assertTrue(quota.record(confirmedReceipt, key(completed)))
        assertFalse(quota.record(confirmedReceipt, key(completed)))
        closure += "COUNT:${quota.completed}"
        closure += "CONTINUE:${restored.evaluateListSnapshot(snapshot, false, 2).nextCandidate?.nameText}"

        assertEquals(
            listOf("READ:next", "REPLY_CONTEXT:今晚有空吗", "SEND:CONFIRMED", "MEDIA:SENT_CONFIRMED",
                "RETURN:false", "COUNT:1", "CONTINUE:next"),
            closure
        )
        assertEquals("next", restored.evaluateListSnapshot(snapshot, false, 2).nextCandidate?.nameText)
        GoldenRuntimeFailureInjections.verifySameWindowPartialDetailIsNotConfirmed()
        GoldenRuntimeFailureInjections.verifyDiagnosticEvidenceOverflowDoesNotBlockPrivateDetail()
        GoldenRuntimeFailureInjections.verifyOwnedPrivateIdentityNavigationRetainsOriginalVisit()
        GoldenRuntimeFailureInjections.verifyPrivateBoundDetailRecoveryIgnoresReasonSpelling()
        GoldenRuntimeFailureInjections.verifyUnboundPrivateRecoveryVetoesFinalWrites()
        GoldenRuntimeFailureInjections.verifyDraftChunkRecovery(PrivateMessagesTaskController.TASK_ID)
        GoldenRuntimeFailureInjections.verifyLateOcrCannotCloseFreshRead()
        GoldenRuntimeFailureInjections.verifyPrivateOcrFailureDoesNotReturnOrCount()
        GoldenRuntimeFailureInjections.verifyVerifiedGreetingInboxReturnCanTransferPrivateLease()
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
                override fun navigateBackToSessionList(): Boolean = false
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
            val coordinator = coordinator(FakeScheduler(), TestMessagePort(), inspect = { snapshot("chat") })
            coordinator.deferredSendProofRetryAttempt = 3
            coordinator.renewVisit()
            coordinator.invalidateMessageReadTransaction()
            coordinator.cancelMessageReadRetry()
            assertEquals(3, coordinator.deferredSendProofRetryAttempt)
        }

        fun duplicateAdapterCallbacksDeliverOnlyTheFirstBatch() {
            val snapshot = snapshot("duplicate")
            val scheduler = FakeScheduler()
            val port = TestMessagePort()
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
            val scheduler = FakeScheduler()
            val port = TestMessagePort()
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
            scheduler: FakeScheduler = FakeScheduler(),
            port: TestMessagePort,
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

        private class TestMessagePort : ChatMessagePort {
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

        private class FakeScheduler : TaskScheduler {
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
        private class FakeProvider(private val output: String) : AiModelProvider {
            var callCount = 0
            var lastRequest: AiModelRequest? = null

            override fun generate(request: AiModelRequest): AiModelResult {
                callCount++
                lastRequest = request
                return AiModelResult(output, "fake", "test")
            }
        }

        private val grantedConsent = AiModelCloudConsent { true }

        private fun context(content: String = "你好") = ConversationContext(
            contactId = "c1", conversationId = "v1",
            messages = listOf(AiModelMessage(AiModelMessage.Role.USER, content)),
            insertedCount = 1, duplicateCount = 0, rejectedCount = 0, hasVerifiedIncoming = true
        )

        fun unverifiedIdentityRequiresHumanReview() {
            val provider = FakeProvider(replyJson("你好"))
            val engine = AiReplyDecisionEngine(provider, grantedConsent)
            val result = engine.decide(AiReplyDecisionInput(context(), contactIdentityVerified = false, requestId = "r1"))
            assertEquals(AiReplyExecutionStatus.IDENTITY_RETRYABLE, execution(result).status)
            assertEquals(0, provider.callCount)
        }

        fun cloudProcessingIsDeniedUntilUserConsentIsGranted() {
            val provider = FakeProvider(replyJson("你好"))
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
                val result = AiReplyDecisionEngine(FakeProvider(output), grantedConsent).decide(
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
            val provider = FakeProvider(replyJson("你好"))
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
            for (duplicate in listOf(true, false)) {
                val segments = SegmentLedger()
                val tasks = TaskLedger()
                val f = Fixture(segmentRepository = segments, taskRepository = tasks)
                val conversation = requireNotNull(f.snapshot.conversationIdentityKey())
                val records = ReplySegmentTaskFactory.create("original-request", conversation,
                    listOf("first", "second"), 100L)
                records.forEach { record ->
                    segments.save(record.copy(status = ReplySegmentTaskStatus.SENT,
                        confirmationId = if (duplicate) "same-receipt" else "receipt-" + record.segmentIndex,
                        sendRequestKey = "owner-key"))
                }
                tasks.save(ReplyTaskRecord("owner-key", conversation, "original-logical-message", "revision",
                    ReplyTaskStatus.SENT, "original-request", 110L))
                val result = f.coordinator.confirmSendTransaction(f.batch, f.snapshot, 50L)
                assertEquals(if (duplicate) SendConfirmationResult.UNKNOWN else SendConfirmationResult.CONFIRMED,
                    result.status)
                assertEquals(if (duplicate) null else "receipt-1", result.finalSendConfirmationId)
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

internal object GoldenRuntimeFailureInjections {
        private data class PreScrollPageRecoveryFixture(
            val scheduler: FakeScheduler,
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
            val scheduler = FakeScheduler()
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
            val scheduler: FakeScheduler,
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
            val scheduler = FakeScheduler()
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

        private fun runUntilLog(scheduler: FakeScheduler, logs: List<String>, marker: String) {
            var steps = 0
            while (logs.none { it.contains(marker) } && steps < 40 && scheduler.pendingCount() > 0) {
                scheduler.runNext()
                steps++
            }
            assertTrue("Expected log marker not reached: $marker; recent logs=${logs.takeLast(12)}", logs.any { it.contains(marker) })
        }

        private fun runUntilShortestDelay(scheduler: FakeScheduler, maxSteps: Int, condition: () -> Boolean) {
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
            runUntilLog(fixture.scheduler, fixture.logs, "PAIRED_QUOTA[COUNT] task=GREETINGS;completed=1/2")
            assertEquals(1, owner.greetingSliceQuota.completed)
            assertEquals("AI_REPLY_RECEIVED_GREETINGS", fixture.ownership.activeTaskId())
            assertEquals(0, port.receivedGreetingsPriorityReturns)
            val idleStepsBefore = port.receivedGreetingsIdleSteps
            runUntilShortestDelay(fixture.scheduler, 40) { port.receivedGreetingsIdleSteps > idleStepsBefore }
            assertEquals(1, owner.greetingSliceQuota.completed)
            assertEquals(0, port.receivedGreetingsPriorityReturns)
            port.greetingVerifiedReturnReceipts = listOf("greeting-a", "greeting-b")
            runUntilLog(fixture.scheduler, fixture.logs, "跨任务交接[PRIVATE_LEASE_TRANSFERRED]")
            assertEquals("AI_REPLY_PRIVATE_MESSAGES", fixture.ownership.activeTaskId())
            assertEquals(0, owner.greetingSliceQuota.completed)
            assertEquals(0, owner.privateSliceQuota.completed)
            assertEquals(setOf("retained-offscreen"), executor.lockedUnreadSessionKeys)
            assertEquals("retained-offscreen", executor.checkpointNextCursorKey)
            // The real scheduler immediately starts verified recovery of the retained inbox.
            // Wait for its existing gate, not a new lease or a synthetic quota reset.
            awaitPreScrollRecovery(fixture)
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

        private fun runUntil(scheduler: FakeScheduler, maxSteps: Int, condition: () -> Boolean) {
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
            scheduler: FakeScheduler,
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
            onGreetingDraftConversationObserved = { batch, _, _, _ -> greetingDraft(batch) },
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
            val scheduler = FakeScheduler()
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
                val scheduler = FakeScheduler()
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
                assertEquals(DraftSegments.split(answer).size, writes.size)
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
            val scheduler = FakeScheduler()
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
            val scheduler = FakeScheduler()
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
            val scheduler = FakeScheduler()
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
            val scheduler = FakeScheduler()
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
            val scheduler = FakeScheduler()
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
            val scheduler = FakeScheduler()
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
            assertTrue(logs.none { it.contains("AI 发送成功记录") })
        }

        fun verifyGreetingPersistenceFailureBlocksReturn() {
            val scheduler = FakeScheduler()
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
            assertEquals(0, port.greetingDetailCompletionCalls)
            assertEquals(0, port.navigateBackCalls)
            assertEquals(1, port.persistedChatSamples)
            assertTrue(logs.any { it.contains("SEND_FACT_NOT_PERSISTED") })
            port.greetingSendJournalAccepted = true
            handleGreetingTestBatch(runtime, batch, port.page)
            assertEquals(1, port.greetingDetailCompletionCalls)
            assertEquals(2, port.persistedChatSamples)
            assertEquals(1, consumed)
            assertEquals(2, port.greetingSendJournalWrites)
        }

        fun verifyVerifiedGreetingInboxReturnCanTransferPrivateLease() {
            val scheduler = FakeScheduler()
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
            override fun navigateBackToSessionList(): Boolean {
                navigateBackCalls++
                if (navigateBackCalls <= rejectBackAttempts) return false
                if (navigateBackCalls > backNoOpAttempts) pageAfterBack?.let { page = it }
                return true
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

        private class FakeScheduler : TaskScheduler {
            private data class Entry(val delay: Long, val block: () -> Unit, var cancelled: Boolean = false)
            private val entries = ArrayList<Entry>()

            override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask {
                val entry = Entry(delayMillis, task)
                entries += entry
                return ScheduledTask { entry.cancelled = true }
            }

            fun pendingCount(): Int = entries.count { !it.cancelled }
            fun nextDelay(): Long = entries.firstOrNull { !it.cancelled }?.delay ?: -1L
            fun hasPendingDelay(delayMillis: Long): Boolean =
                entries.any { !it.cancelled && it.delay == delayMillis }

            fun runNext() {
                val entry = entries.firstOrNull { !it.cancelled } ?: error("No pending task")
                entry.cancelled = true
                entry.block()
            }

            /** New recovery tests model delay ordering; the legacy FIFO fixture remains unchanged. */
            fun runNextShortestDelay() {
                val entry = entries.filterNot { it.cancelled }.minByOrNull { it.delay }
                    ?: error("No pending task")
                entry.cancelled = true
                entry.block()
            }

            /** Deliver ready async callbacks in FIFO order; never advance a delayed timer. */
            fun drainImmediateTasks() {
                var remaining = 32
                while (hasPendingDelay(0L) && remaining-- > 0) {
                    runNextWithDelay(0L)
                }
                assertFalse("Immediate callback queue did not quiesce", hasPendingDelay(0L))
            }

            fun runNextWithDelay(delayMillis: Long) {
                while (entries.none { !it.cancelled && it.delay == delayMillis }) {
                    val prerequisite = entries.firstOrNull {
                        !it.cancelled && it.delay <= delayMillis && it.delay in setOf(0L, 180L)
                    } ?: error("No pending task with delay=$delayMillis")
                    prerequisite.cancelled = true
                    prerequisite.block()
                }
                val entry = entries.firstOrNull { !it.cancelled && it.delay == delayMillis }
                    ?: error("No pending task with delay=$delayMillis")
                entry.cancelled = true
                entry.block()
            }
        }

        fun verifyLateOcrCannotCloseFreshRead() {
            val scheduler = CoordinatorFakeScheduler()
            val page = snapshot("original-detail")
            val refreshed = snapshot("fresh-detail")
            val port = TestMessagePort()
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
            port: TestMessagePort,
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

        private class TestMessagePort : ChatMessagePort {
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
            override fun navigateBackToSessionList(): Boolean = false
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
    @Test
    fun completionReceiptIsVisitLocalAndClearsOnlyWhenConfirmationRetires() {
        val executor = PrivateMessagesTraversalTaskExecutor()
        executor.currentSessionKey = "session"
        executor.checkpointLastSuccessfulTaskId = "durable-prior-receipt"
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
        val executor = PrivateMessagesTraversalTaskExecutor().apply {
            initialUnreadGateSwipeCompleted = true
        }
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
        val executor = PrivateMessagesTraversalTaskExecutor().apply {
            initialUnreadGateSwipeCompleted = true
        }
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
        val unread = candidate(0, "Unread", ChatUnreadStatus.UNREAD)
        val unknown = candidate(1, "Unknown", ChatUnreadStatus.UNKNOWN)

        executor.recordViewportUnreadEvidence(snapshot(unread), receivedGreetingsActive = false)
        assertTrue(executor.normalInboxHadUnread)
        assertFalse(executor.normalInboxUnreadStateUnknown)

        executor.normalInboxHadUnread = false
        executor.recordViewportUnreadEvidence(snapshot(unknown), receivedGreetingsActive = false)
        assertFalse(executor.normalInboxHadUnread)
        assertTrue(executor.normalInboxUnreadStateUnknown)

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
        assertTrue(executor.normalInboxHadUnread)
        assertTrue(executor.normalInboxUnreadStateUnknown)

        executor.normalInboxHadUnread = false
        executor.normalInboxUnreadStateUnknown = false
        executor.recordViewportUnreadEvidence(snapshot(unread, unknown), receivedGreetingsActive = true)
        assertFalse(executor.normalInboxHadUnread)
        assertFalse(executor.normalInboxUnreadStateUnknown)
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
        val executor = PrivateMessagesTraversalTaskExecutor().apply {
            initialUnreadGateSwipeCompleted = true
            lockedUnreadSetFinalized = true
            phase = SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP
        }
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
        val executor = PrivateMessagesTraversalTaskExecutor().apply {
            initialUnreadGateSwipeCompleted = true
            lockedUnreadSetFinalized = true
            phase = SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP
        }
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
        val executor = PrivateMessagesTraversalTaskExecutor().apply {
            initialUnreadGateSwipeCompleted = true
        }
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
        val executor = PrivateMessagesTraversalTaskExecutor().apply {
            initialUnreadGateSwipeCompleted = true
        }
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
        executor.checkpointLastSuccessfulTaskId = "verified-send"
        executor.checkpointRunGeneration = 7L
        executor.checkpointNextCursorKey = "old-cursor"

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
        executor.checkpointRunGeneration = 42L
        executor.checkpointLastSuccessfulTaskId = "confirmed-a-or-b-receipt"
        executor.checkpointNextCursorKey = key(b)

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
        executor.checkpointLastSuccessfulTaskId = "previous-confirmed-send"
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
        executor.checkpointLastSuccessfulTaskId = "confirmed-send-prior-round"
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
        executor.checkpointLastSuccessfulTaskId = "confirmed-receipt"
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
        executor.checkpointRunGeneration = 17L
        executor.checkpointLastSuccessfulTaskId = "confirmed-prior-send"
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
        executor.checkpointLastSuccessfulTaskId = "confirmed-send-unchanged"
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
        val executor = PrivateMessagesTraversalTaskExecutor().apply {
            initialInboxPositionCheckCompleted = true
            initialUnreadGateSwipeCompleted = true
            lockedUnreadSetFinalized = true
            phase = SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP
        }
        val done = candidate(0, "Done", ChatUnreadStatus.READ)
        val pending = candidate(1, "Pending", ChatUnreadStatus.UNREAD)
        val unseen = candidate(2, "Previously unseen", ChatUnreadStatus.UNREAD)
        val original = snapshot(done, pending)
        executor.recordVerifiedViewport(original)
        executor.rememberRecoveryAnchor(done)
        executor.attemptedSessionKeys += key(done)
        executor.lockedUnreadSessionKeys += setOf(key(done), key(pending))
        executor.checkpointLastSuccessfulTaskId = "confirmed-send"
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
        val executor = PrivateMessagesTraversalTaskExecutor().apply {
            initialInboxPositionCheckCompleted = true
            initialUnreadGateSwipeCompleted = true
            lockedUnreadSetFinalized = true
            phase = SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP
        }
        val processed = candidate(0, "Processed", ChatUnreadStatus.READ)
        val nowReadBefore = candidate(1, "Now read", ChatUnreadStatus.UNREAD)
        val missing = candidate(2, "Offscreen pending", ChatUnreadStatus.UNREAD)
        val damaged = candidate(3, "Incomplete", ChatUnreadStatus.UNREAD, previewBoundsValid = false)
        executor.attemptedSessionKeys += key(processed)
        executor.lockedUnreadSessionKeys += setOf(key(processed), key(nowReadBefore), key(missing))
        executor.recordVerifiedViewport(snapshot(processed, nowReadBefore))
        executor.checkpointLastSuccessfulTaskId = "receipt"
        executor.checkpointNextCursorKey = key(missing)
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
        val executor = PrivateMessagesTraversalTaskExecutor().apply {
            initialInboxPositionCheckCompleted = true
            initialUnreadGateSwipeCompleted = true
            lockedUnreadSetFinalized = true
            phase = SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP
        }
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
        val executor = PrivateMessagesTraversalTaskExecutor().apply {
            initialInboxPositionCheckCompleted = true
            initialUnreadGateSwipeCompleted = true
            lockedUnreadSetFinalized = true
            phase = SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP
        }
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
        assertTrue(restored.pendingKnownUnreadKeys().isEmpty())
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
        assertTrue(restored.completeCurrentUnfinishedSession())
        assertTrue(restored.checkpoint().unfinishedSessions.isEmpty())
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
        val executor = PrivateMessagesTraversalTaskExecutor().apply {
            initialInboxPositionCheckCompleted = true
            initialUnreadGateSwipeCompleted = true
            lockedUnreadSetFinalized = true
            phase = SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP
        }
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
        val executor = PrivateMessagesTraversalTaskExecutor().apply {
            initialUnreadGateSwipeCompleted = true
            lockedUnreadSetFinalized = true
            phase = SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP
        }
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
        val executor = PrivateMessagesTraversalTaskExecutor().apply {
            initialUnreadGateSwipeCompleted = true
            lockedUnreadSetFinalized = true
            phase = SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP
        }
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
        val executor = PrivateMessagesTraversalTaskExecutor().apply {
            initialUnreadGateSwipeCompleted = true
            lockedUnreadSetFinalized = true
            phase = SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP
        }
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
        val executor = PrivateMessagesTraversalTaskExecutor().apply {
            initialUnreadGateSwipeCompleted = true
            lockedUnreadSetFinalized = true
            phase = SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP
        }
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
        val executor = PrivateMessagesTraversalTaskExecutor().apply {
            initialUnreadGateSwipeCompleted = true
            lockedUnreadSetFinalized = true
            phase = SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP
        }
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
        val executor = PrivateMessagesTraversalTaskExecutor().apply {
            initialUnreadGateSwipeCompleted = true
            lockedUnreadSetFinalized = true
            phase = SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP
        }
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
            checkpointLastSuccessfulTaskId = "confirmed-prior-send"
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
            checkpointNextCursorKey = "original-cursor"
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
            checkpointLastSuccessfulTaskId = "prior-confirmed-receipt"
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
