package com.freedom.features.aireply.ai

import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.features.aireply.domain.message.*
import org.junit.Assert.*
import org.junit.Test

class EffectiveChatMessageSequenceTest {
    private val viewport = ScreenRect(0, 0, 720, 1400)
    private fun bounds(index: Int) = ScreenRect(0, index * 100, 720, index * 100 + 100)
    private fun row(index: Int, kind: ChatMessageRowKind, reason: ChatMessageRowReason) =
        ChatMessageRowClassification(index, bounds(index), kind, reason)
    private fun chat(index: Int) = row(index, ChatMessageRowKind.CHAT_MESSAGE, ChatMessageRowReason.FORMAL_MESSAGE_BODY)
    private fun auxiliary(index: Int) = row(index, ChatMessageRowKind.NON_MESSAGE, ChatMessageRowReason.NO_CHAT_MESSAGE_OWNERSHIP)
    private fun unknown(index: Int) = row(index, ChatMessageRowKind.UNKNOWN, ChatMessageRowReason.UNRECOGNIZED_STRUCTURE)
    private fun text(index: Int) = ChatMessage("m$index", ChatMessageDirection.INCOMING, ChatMessageType.TEXT,
        "你好", bounds(index), DirectionEvidence.LAYOUT_ID_AND_HIERARCHY, observationRowIndex = index)
    private fun visual(index: Int) = text(index).copy(type = ChatMessageType.EMOJI, content = null,
        contentQuality = MessageContentQuality.AMBIGUOUS)
    private val observedRows = listOf(auxiliary(0), chat(1), auxiliary(2), chat(3), chat(4), auxiliary(5), auxiliary(6))
    private fun resolve(rows: List<ChatMessageRowClassification>, complete: Map<Int, ScreenRect> = mapOf(4 to bounds(4)),
        reliable: Boolean = true, last: Int = 6) =
        ChatMessageBatch.resolveCompleteEffectiveTail(rows, last, complete, viewport, reliable)
    private fun batch(rows: List<ChatMessageRowClassification> = observedRows,
        messages: List<ChatMessage> = listOf(text(1), text(3), visual(4))) =
        ChatMessageBatch(MessageReadStatus.SUCCESS, "window", messages, rows.size, messages.size,
            false, 1L, coordinateListBounds = viewport, rowClassifications = rows,
            completeEffectiveTailRowBounds = resolve(rows))

    @Test fun capturedNoticeAndCardSuffixDoesNotObscureEffectiveTail() {
        val value = batch()
        assertEquals(bounds(4), value.effectiveTailRowBounds)
        assertNull(value.completeTailRowBounds) // never repurpose physical send proof
        assertEquals(listOf(1, 3, 4), value.effectiveRows.map { it.rowIndex })
        assertEquals(listOf(4, 3, 1), value.effectiveMessagesBottomToTop.map { it.observationRowIndex })
        assertTrue(value.areConsecutiveEffectiveMessages(text(3), text(1)))
        assertTrue(value.areConsecutiveEffectiveMessages(visual(4), text(3)))
        assertEquals(text(3), VisibleDraftContext.replyTarget(value))
        assertEquals("INCOMING_TEXT_BEFORE_ISOLATED_VISUAL", VisibleDraftContext.assess(value).reason)
        assertEquals(2, VisibleDraftContext.build(value)!!.messages.size)
    }

    @Test fun recordedPage026BoundsProveVisualTailWithoutChangingPhysicalProof() {
        val raw = listOf(
            ScreenRect(0, 293, 720, 322), ScreenRect(0, 322, 720, 512),
            ScreenRect(0, 512, 720, 583), ScreenRect(0, 583, 720, 703),
            ScreenRect(0, 703, 720, 919), ScreenRect(0, 919, 720, 990),
            ScreenRect(0, 990, 720, 1359))
        val rows = observedRows.map { it.copy(rowBounds = raw[it.rowIndex]) }
        val payloads = listOf(text(1), text(3), visual(4)).map {
            it.copy(bounds = raw[it.observationRowIndex!!])
        }
        val list = ScreenRect(0, 293, 720, 1359)
        val effectiveTail = ChatMessageBatch.resolveCompleteEffectiveTail(rows, 6, mapOf(4 to raw[4]), list, true)
        val value = batch(rows, payloads).copy(coordinateListBounds = list,
            completeEffectiveTailRowBounds = effectiveTail)
        assertEquals(raw[4], value.effectiveTailRowBounds)
        assertNull(value.completeTailRowBounds)
        assertEquals(payloads[1], VisibleDraftContext.replyTarget(value))
    }

    @Test fun tailProofRequiresRealMessageGeometryAndCompleteObservationNotAuxiliaryGeometry() {
        assertNull(resolve(observedRows.map { if (it.rowIndex == 6) unknown(6) else it }))
        assertNull(resolve(observedRows.filterNot { it.rowIndex == 5 }))
        assertNull(resolve(observedRows + auxiliary(6)))
        // Auxiliary UI geometry is not part of message order or tail proof.
        assertEquals(bounds(4), resolve(observedRows.map { if (it.rowIndex == 6) auxiliary(6).copy(rowBounds =
            ScreenRect(0, 600, 720, 1500)) else it }))
        assertEquals(bounds(4), resolve(observedRows.map { if (it.rowIndex == 5) auxiliary(5).copy(rowBounds =
            ScreenRect(0, 450, 720, 600)) else it }))
        assertNull(resolve(observedRows.map { if (it.rowIndex == 4) chat(4).copy(rowBounds =
            ScreenRect(0, 400, 720, 1500)) else it }, mapOf(4 to ScreenRect(0, 400, 720, 1500))))
        assertNull(resolve(observedRows, emptyMap()))
        assertNull(resolve(observedRows, reliable = false))
        assertNull(resolve(observedRows, last = 7))
        assertNull(resolve(listOf(auxiliary(0), auxiliary(1)), last = 1))
    }

    @Test fun unknownMissingAndUnreadRealRowsAreNotRemovedFromContinuityProof() {
        for (replacement in listOf(unknown(2), chat(2), auxiliary(2).copy(reason = ChatMessageRowReason.UNRECOGNIZED_STRUCTURE))) {
            val value = batch(observedRows.map { if (it.rowIndex == 2) replacement else it })
            assertFalse(value.areConsecutiveEffectiveMessages(text(3), text(1)))
            assertEquals(replacement.kind == ChatMessageRowKind.CHAT_MESSAGE,
                value.effectiveRows.any { it.rowIndex == 2 })
        }
        assertFalse(batch(observedRows.filterNot { it.rowIndex == 2 }).areConsecutiveEffectiveMessages(text(3), text(1)))
        val gap = batch(observedRows.map { if (it.rowIndex == 3) unknown(3) else it })
        assertNull(VisibleDraftContext.replyTarget(gap))
        assertNull(AiSafeConversationText.visible(gap, text(3)))
        val unread = batch(messages = listOf(text(1), visual(4)))
        assertNull(VisibleDraftContext.replyTarget(unread))
        assertFalse(unread.hasCompleteEffectiveMessageSequence())
    }

    @Test fun structuralTailProofDoesNotDependOnOcrPayloadAndDoesNotGrantDraftAdmission() {
        val structure = batch(messages = emptyList()).copy(ocrAttempted = false)
        assertTrue(structure.hasResolvedEffectiveTailOwnership())
        assertFalse(VisibleDraftContext.assess(structure).accepted)
        assertFalse(structure.copy(rowClassifications = observedRows.map {
            if (it.rowIndex == 6) unknown(6) else it
        }).hasResolvedEffectiveTailOwnership())
        assertFalse(structure.copy(rowClassifications = observedRows.filterNot { it.rowIndex == 5 })
            .hasResolvedEffectiveTailOwnership())
        assertFalse(structure.copy(rowClassifications = observedRows + auxiliary(6))
            .hasResolvedEffectiveTailOwnership())
        val complete = batch(messages = listOf(text(1).copy(direction = ChatMessageDirection.OUTGOING),
            text(3), text(4)))
        assertTrue(VisibleDraftContext.assess(complete).accepted)
        assertEquals(text(4), VisibleDraftContext.replyTarget(complete))
    }

    @Test fun latestUnknownOrUnreadRowCannotPromoteOlderVerifiedText() {
        val unknownTail = batch(observedRows.map { if (it.rowIndex == 6) unknown(6) else it },
            listOf(text(1), text(3), text(4)))
        assertNull(VisibleDraftContext.replyTarget(unknownTail))
        val missingPayload = batch(messages = listOf(text(1), text(3)))
        assertNull(VisibleDraftContext.replyTarget(missingPayload))
        assertNull(VisibleDraftContext.replyTarget(batch(messages = listOf(text(1),
            text(3).copy(direction = ChatMessageDirection.OUTGOING), visual(4)))))
    }

    @Test fun stableVisualDeferralUsesSameEffectiveSequenceAndRetainsOtherSafetyGates() {
        val value = batch(messages = listOf(text(1), text(3).copy(direction = ChatMessageDirection.OUTGOING), visual(4)))
        fun key(b: ChatMessageBatch) = VisibleDraftContext.stableVisualDeferralKey(b, VisibleDraftContext.assess(b))
        assertNotNull(key(value))
        assertNull(key(value.copy(ocrFailedTargetCount = 1)))
        assertNull(key(value.copy(truncated = true)))
        assertNull(key(value.copy(ocrAdmissionDeferred = true)))
        assertNull(key(value.copy(completeEffectiveTailRowBounds = null)))
        assertNull(key(value.copy(rowClassifications = observedRows.map { if (it.rowIndex == 2) unknown(2) else it })))
    }

    @Test fun conflictingOcrDirectionOrDuplicatePayloadCannotEnterEffectiveSequence() {
        val latest = text(4)
        val target = ChatMessageOcrTarget(4, bounds(4), bounds(4), null, null)
        val classified = observedRows.map {
            if (it.rowIndex == 4) it.copy(direction = ChatMessageDirection.UNKNOWN,
                contentType = ChatMessageType.TEXT) else it
        }
        val conflict = batch(classified, listOf(text(1), text(3), latest)).copy(
            ocrTargets = listOf(target), ocrAttempted = true)
        assertFalse(conflict.hasConfirmedChatRow(latest))
        assertNull(VisibleDraftContext.replyTarget(conflict))
        assertNull(AiSafeConversationText.visible(conflict, latest))
        val duplicate = batch(messages = listOf(text(1), text(3), latest, latest.copy(id = "duplicate")))
        assertFalse(duplicate.hasConfirmedChatRow(latest))
        assertNull(VisibleDraftContext.replyTarget(duplicate))
    }

    @Test fun genericAuxiliaryRowsDoNotParticipateInMessageSequenceOrDraftAdmission() {
        val auxiliary = (0..8).map { index ->
            row(index, ChatMessageRowKind.NON_MESSAGE, ChatMessageRowReason.NO_CHAT_MESSAGE_OWNERSHIP)
                .copy(rowBounds = ScreenRect(0, 0, 720, 1500))
        }
        val rows = auxiliary.map { if (it.rowIndex == 1 || it.rowIndex == 4) chat(it.rowIndex) else it }
        val messages = listOf(text(1), text(4))
        val tail = resolve(rows, last = 8)
        val value = batch(rows, messages).copy(completeEffectiveTailRowBounds = tail)
        assertEquals(listOf(1, 4), value.effectiveRows.map { it.rowIndex })
        assertEquals(listOf(4, 1), value.effectiveMessagesBottomToTop.map { it.observationRowIndex })
        assertTrue(value.areConsecutiveEffectiveMessages(messages[1], messages[0]))
        assertTrue(value.hasCompleteEffectiveMessageSequence())
        assertTrue(value.isLatestEffectiveMessage(messages[1]))
        assertEquals(bounds(4), tail)
        assertEquals(messages[1], VisibleDraftContext.replyTarget(value))
        assertEquals(2, VisibleDraftContext.build(value)!!.messages.size)
        assertNull(value.completeTailRowBounds)
        // Auxiliary content cannot be promoted into the genuine sequence.
        val fake = text(8)
        val injected = value.copy(messages = messages + fake)
        assertFalse(injected.hasConfirmedChatRow(fake))
        assertEquals(messages[1], VisibleDraftContext.replyTarget(injected))
        assertNull(AiSafeConversationText.visible(injected, fake))
    }

    @Test fun observationFailureIsNotAnAuxiliaryRowAndUnreadRealMessageIsNotSkipped() {
        val generic = row(6, ChatMessageRowKind.NON_MESSAGE, ChatMessageRowReason.NO_CHAT_MESSAGE_OWNERSHIP)
        val rows = observedRows.dropLast(1) + generic
        val value = batch(rows, listOf(text(1), text(3), text(4)))
        assertEquals(text(4), VisibleDraftContext.replyTarget(value))
        for (reason in listOf(ChatMessageRowReason.ROW_UNAVAILABLE, ChatMessageRowReason.ROW_NOT_VISIBLE,
            ChatMessageRowReason.INCOMPLETE_STRUCTURE, ChatMessageRowReason.UNRECOGNIZED_STRUCTURE)) {
            val unresolved = generic.copy(kind = ChatMessageRowKind.UNKNOWN, reason = reason)
            val failed = value.copy(rowClassifications = rows.dropLast(1) + unresolved)
            assertEquals(value.effectiveRows, failed.effectiveRows)
            assertFalse(failed.isLatestEffectiveMessage(text(4)))
            assertFalse(failed.hasCompleteEffectiveMessageSequence())
            assertNull(VisibleDraftContext.replyTarget(failed))
        }
        val unread = value.copy(rowClassifications = rows.dropLast(1) + chat(6))
        assertFalse(unread.isLatestEffectiveMessage(text(4)))
        assertNull(VisibleDraftContext.replyTarget(unread))
        val outgoing = value.copy(messages = listOf(text(1), text(3),
            text(4).copy(direction = ChatMessageDirection.OUTGOING)))
        assertEquals("LATEST_MESSAGE_OUTGOING", VisibleDraftContext.assess(outgoing).reason)
    }

    @Test fun rawIndicesAndOcrEvidenceAreNotRenumberedOrUpgraded() {
        val value = batch()
        assertEquals(3, value.effectiveMessagesBottomToTop[1].observationRowIndex)
        assertNull(AiSafeConversationText.visible(value, text(2)))
        assertNull(AiSafeConversationText.visible(value, text(3).copy(bounds = bounds(2))))
        val legacy = value.copy(rowClassifications = emptyList(), completeTailRowBounds = bounds(4))
        assertEquals(bounds(4), legacy.effectiveTailRowBounds)
        assertFalse(legacy.areConsecutiveEffectiveMessages(text(3), text(1)))
    }
}
