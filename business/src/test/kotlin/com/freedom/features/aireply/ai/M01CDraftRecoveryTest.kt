package com.freedom.features.aireply.ai

import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.runtime.ScheduledTask
import com.freedom.core.runtime.TaskScheduler
import com.freedom.features.aireply.ChatMessageReadCoordinator
import com.freedom.features.aireply.domain.message.*
import com.freedom.features.aireply.ports.ChatMessagePort
import com.freedom.features.aireply.ports.ChatPageSnapshot
import org.junit.Assert.*
import org.junit.Test

class M01CDraftRecoveryTest {
    private val raw = listOf(
        ScreenRect(0, 293, 720, 322), ScreenRect(0, 322, 720, 512),
        ScreenRect(0, 512, 720, 583), ScreenRect(0, 583, 720, 703),
        ScreenRect(0, 703, 720, 919), ScreenRect(0, 919, 720, 990),
        ScreenRect(0, 990, 720, 1359))
    private fun row(i: Int, kind: ChatMessageRowKind, reason: ChatMessageRowReason) =
        ChatMessageRowClassification(i, raw[i], kind, reason)
    private val rows = listOf(
        row(0, ChatMessageRowKind.NON_MESSAGE, ChatMessageRowReason.NO_CHAT_MESSAGE_OWNERSHIP),
        row(1, ChatMessageRowKind.CHAT_MESSAGE, ChatMessageRowReason.FORMAL_MESSAGE_BODY),
        row(2, ChatMessageRowKind.NON_MESSAGE, ChatMessageRowReason.NO_CHAT_MESSAGE_OWNERSHIP),
        row(3, ChatMessageRowKind.CHAT_MESSAGE, ChatMessageRowReason.FORMAL_MESSAGE_BODY),
        row(4, ChatMessageRowKind.CHAT_MESSAGE, ChatMessageRowReason.FORMAL_MESSAGE_BODY),
        row(5, ChatMessageRowKind.NON_MESSAGE, ChatMessageRowReason.NO_CHAT_MESSAGE_OWNERSHIP),
        row(6, ChatMessageRowKind.NON_MESSAGE, ChatMessageRowReason.NO_CHAT_MESSAGE_OWNERSHIP))
    private fun text(i: Int, direction: ChatMessageDirection = ChatMessageDirection.INCOMING) =
        ChatMessage("m$i", direction, ChatMessageType.TEXT, "你好", raw[i],
            DirectionEvidence.LAYOUT_ID_AND_HIERARCHY, observationRowIndex = i)
    private fun visual() = text(4).copy(type = ChatMessageType.EMOJI, content = null,
        contentQuality = MessageContentQuality.AMBIGUOUS)
    private fun batch(messages: List<ChatMessage> = listOf(text(1), text(3), visual())) =
        ChatMessageBatch(MessageReadStatus.SUCCESS, "window", messages, rows.size, messages.size,
            false, 1L, rowClassifications = rows, completeEffectiveTailRowBounds = raw[4],
            observationBatchId = "batch-1")
    private fun deferredBatch() = batch(listOf(text(1), text(3, ChatMessageDirection.OUTGOING), visual()))

    @Test fun capturedSystemSuffixAdmitsOnlyVerifiedTextWithoutRetryOrDeferral() {
        val value = batch()
        val admission = VisibleDraftContext.assess(value)
        assertTrue(admission.accepted)
        assertEquals(VisibleDraftContext.RecoveryAction.NONE, admission.recoveryAction)
        assertEquals("INCOMING_TEXT_BEFORE_ISOLATED_VISUAL", admission.reason)
        assertEquals(text(3), admission.replyTarget)
        assertEquals(2, VisibleDraftContext.build(value)!!.messages.size)
        assertNull(VisibleDraftContext.stableVisualDeferralKey(value, admission))
        assertNull(value.completeTailRowBounds)
    }

    @Test fun missingTailAndUnknownIntermediateRowsHaveSpecificReadOnlyReasons() {
        val missingTail = batch().copy(completeEffectiveTailRowBounds = null)
        val missingText = batch(listOf(text(1), visual()))
        val unknown = batch().copy(rowClassifications = rows.map {
            if (it.rowIndex == 3) it.copy(kind = ChatMessageRowKind.UNKNOWN,
                reason = ChatMessageRowReason.UNRECOGNIZED_STRUCTURE) else it
        })
        val cases = listOf(missingTail to "VISUAL_TAIL_GEOMETRY_UNCONFIRMED",
            missingText to "VISUAL_PREDECESSOR_GAP", unknown to "VISUAL_PREDECESSOR_GAP")
        for ((value, detail) in cases) {
            val result = VisibleDraftContext.assess(value)
            assertFalse(result.accepted)
            assertTrue(result.retryable)
            assertEquals(detail, result.detail)
            assertEquals(VisibleDraftContext.RecoveryAction.READ_ONLY_RECHECK, result.recoveryAction)
            assertNull(VisibleDraftContext.stableVisualDeferralKey(value, result))
        }
    }

    @Test fun failedOrUnverifiedContentNeverGrantsStableVisualDeferralOrLocalCompletion() {
        val failedVisual = batch(listOf(visual().copy(contentQuality = MessageContentQuality.FAILED)))
        val ambiguousPredecessor = batch(listOf(text(1), text(3).copy(
            contentQuality = MessageContentQuality.UNVERIFIED), visual()))
        val wrongDirection = batch(listOf(text(1), text(3).copy(
            direction = ChatMessageDirection.UNKNOWN), visual()))
        val invalid = listOf(failedVisual, ambiguousPredecessor, wrongDirection,
            deferredBatch().copy(ocrFailedTargetCount = 1),
            deferredBatch().copy(ocrAdmissionDeferred = true),
            deferredBatch().copy(status = MessageReadStatus.OCR_PARTIAL))
        for (value in invalid) {
            val result = VisibleDraftContext.assess(value)
            assertFalse(result.accepted)
            assertTrue(result.retryable)
            assertEquals(VisibleDraftContext.RecoveryAction.READ_ONLY_RECHECK, result.recoveryAction)
            assertNull(VisibleDraftContext.stableVisualDeferralKey(value, result))
            assertNull(VisibleDraftContext.build(value))
        }
    }

    @Test fun stableVisualProofIsBoundToOneObservationAndDoesNotAuthorizeSend() {
        val value = deferredBatch()
        val result = VisibleDraftContext.assess(value)
        assertFalse(result.accepted)
        assertTrue(result.retryable)
        assertEquals("VISUAL_TAIL_NO_REPLYABLE_TEXT", result.detail)
        assertEquals(VisibleDraftContext.RecoveryAction.VERIFY_STABLE_VISUAL, result.recoveryAction)
        assertNotNull(VisibleDraftContext.stableVisualDeferralKey(value, result))
        assertNull(VisibleDraftContext.stableVisualDeferralKey(value.copy(), result))
        assertNull(VisibleDraftContext.build(value))
        assertFalse(result.toString().contains("window"))
        assertNull(VisibleDraftContext.stableVisualDeferralKey(value,
            VisibleDraftContext.Admission(false, true, "CLASSIFIED_VISUAL_PENDING_CONTEXT")))
    }

    @Test fun stabilityRequiresTwoFreshMatchingObservationsWithinOneVisit() {
        val scheduler = object : TaskScheduler {
            override fun schedule(delayMs: Long, task: () -> Unit): ScheduledTask = ScheduledTask {}
        }
        val port = object : ChatMessagePort {
            override fun readRecentMessages(page: ChatPageSnapshot, limit: Int): ChatMessageBatch =
                error("pure stability test must not read or operate UI")
        }
        val coordinator = ChatMessageReadCoordinator(scheduler, port, { true }, { null },
            { _, _, _ -> false }, { false }, { _, _, _ -> }, {}, {})
        fun observe(value: ChatMessageBatch) =
            coordinator.observeStableVisualReadFailure(value, VisibleDraftContext.assess(value))
        val first = deferredBatch()
        val second = first.copy(observationBatchId = "batch-2", capturedAtMillis = 2L)
        assertFalse(observe(first))
        assertFalse(observe(first.copy()))
        assertFalse(observe(first.copy(observationBatchId = "batch-2")))
        assertTrue(observe(second))
        coordinator.renewVisit()
        assertFalse(observe(second))
        assertFalse(observe(second.copy(ocrFailedTargetCount = 1)))
        assertFalse(observe(second.copy(observationBatchId = "batch-3", capturedAtMillis = 3L)))
        assertTrue(observe(second.copy(observationBatchId = "batch-4", capturedAtMillis = 4L)))
    }

    @Test fun textRejectionUsesSharedSafeTextEvidenceWithoutRawPayloadInDiagnostics() {
        val bad = text(4).copy(content = "[表情/图形未识别]")
        val value = batch(listOf(text(1), text(3), bad))
        val result = VisibleDraftContext.assess(value)
        assertEquals("LATEST_TEXT_OR_DIRECTION_UNVERIFIED", result.reason)
        assertEquals("LEGACY_TEXT_REJECTED", result.detail)
        assertEquals(VisibleDraftContext.RecoveryAction.READ_ONLY_RECHECK, result.recoveryAction)
        assertFalse(result.toString().contains(bad.content!!))
    }
}
