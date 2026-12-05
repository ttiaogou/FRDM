package com.freedom.features.aireply.ai

import com.freedom.features.aireply.domain.message.*

/** 草稿仅使用已验证文字；写入安全性由当前会话和输入框的实时校验确认。 */
internal object VisibleDraftContext {
    enum class RecoveryAction { NONE, READ_ONLY_RECHECK, VERIFY_STABLE_VISUAL, VERIFY_STABLE_UNREADABLE_OCR }

    /** Short-lived proof tied to the exact admitted observation, never a UI/send permit. */
    class VisualDeferralProof internal constructor(
        private val observedBatch: ChatMessageBatch, private val key: List<String>
    ) {
        fun keyFor(batch: ChatMessageBatch): List<String>? = key.takeIf { observedBatch === batch }
        override fun toString(): String = "VisualDeferralProof([REDACTED])"
    }

    data class Admission(
        val accepted: Boolean, val retryable: Boolean, val reason: String,
        val replyTarget: ChatMessage? = null,
        val detail: String = reason,
        private val visualProof: VisualDeferralProof? = null
    ) {
        val recoveryAction: RecoveryAction get() = when {
            accepted || !retryable -> RecoveryAction.NONE
            visualProof != null && reason == "OCR_VISUAL_CONTENT_UNRESOLVED" -> RecoveryAction.VERIFY_STABLE_UNREADABLE_OCR
            visualProof != null && reason == "CLASSIFIED_VISUAL_PENDING_CONTEXT" -> RecoveryAction.VERIFY_STABLE_VISUAL
            else -> RecoveryAction.READ_ONLY_RECHECK
        }

        fun stableVisualKeyFor(batch: ChatMessageBatch): List<String>? =
            if (recoveryAction == RecoveryAction.VERIFY_STABLE_VISUAL ||
                recoveryAction == RecoveryAction.VERIFY_STABLE_UNREADABLE_OCR) visualProof?.keyFor(batch) else null
    }

    private fun retry(reason: String, detail: String = reason) = Admission(false, true, reason, detail = detail)
    private fun visualRetry(detail: String) = retry("CLASSIFIED_VISUAL_PENDING_CONTEXT", detail)

    /** Only positively typed, isolated non-text rows with known incoming direction may be
     * crossed. UNKNOWN means unresolved payload, not evidence of a visual-only message.
     * In classified batches the same observed row must independently agree with the payload
     * type; a structural ownership proof alone does not classify its contents. */
    private fun isolatedIncomingVisual(batch: ChatMessageBatch, message: ChatMessage): Boolean =
        message.direction == ChatMessageDirection.INCOMING &&
            message.directionEvidence != DirectionEvidence.AMBIGUOUS &&
            message.content == null &&
            message.contentQuality in setOf(MessageContentQuality.UNVERIFIED, MessageContentQuality.AMBIGUOUS) &&
            message.type in setOf(ChatMessageType.EMOJI, ChatMessageType.IMAGE,
                ChatMessageType.VOICE, ChatMessageType.VIDEO) &&
            batch.hasConfirmedChatRow(message) &&
            (batch.rowClassifications.isEmpty() ||
                batch.effectiveRows.singleOrNull {
                    it.rowIndex == message.observationRowIndex && it.rowBounds == message.bounds
                }?.contentType == message.type)

    fun replyTarget(batch: ChatMessageBatch): ChatMessage? = assess(batch).replyTarget

    /**
     * Identity of a fully observed, non-actionable visual tail, not a send permit.
     * Never use OCR hallucinated graphic text as a stability key. Failed OCR,
     * incomplete rows and unknown sender remain ordinary read-recovery cases.
     */
    fun stableVisualDeferralKey(batch: ChatMessageBatch, admission: Admission): List<String>? =
        admission.stableVisualKeyFor(batch)

    /** Only called when the target search has proved there is no eligible text before the
     * isolated visual tail. A gap, failed OCR or unresolved direction is read-only recovery,
     * not a stable no-reply observation. The coordinator still requires two fresh observations.
     */
    private fun visualDeferralAdmission(batch: ChatMessageBatch, rows: List<ChatMessage>): Admission {
        if (batch.windowSessionKey.isNullOrBlank() || !batch.coordinateSpaceReliable ||
            batch.truncated || batch.status != MessageReadStatus.SUCCESS ||
            batch.ocrAdmissionDeferred || batch.ocrRetryableFailure || batch.ocrFailedTargetCount != 0 ||
            (batch.ocrTargets.isNotEmpty() && !batch.ocrAttempted)
        ) return visualRetry("VISUAL_DEFERRAL_READ_INCOMPLETE")
        val latest = rows.firstOrNull() ?: return visualRetry("VISUAL_TAIL_UNAVAILABLE")
        if (!isolatedIncomingVisual(batch, latest) || !batch.hasCompleteEffectiveTail(latest))
            return visualRetry("VISUAL_TAIL_GEOMETRY_UNCONFIRMED")
        if (!batch.hasCompleteEffectiveMessageSequence() ||
            rows.any { it.observationRowIndex == null || it.bounds.isEmpty } ||
            rows.zipWithNext().any { (newer, older) ->
                !batch.areConsecutiveEffectiveMessages(newer, older)
            }
        ) return visualRetry("VISUAL_SEQUENCE_INCOMPLETE")
        if (batch.ocrTargets.any { target -> target.isMessageTextTarget &&
                rows.none { it.observationRowIndex == target.rowIndex && it.bounds == target.rowBounds } })
            return visualRetry("VISUAL_OCR_TARGET_UNMERGED")
        if (rows.any { it.direction == ChatMessageDirection.UNKNOWN ||
                it.directionEvidence == DirectionEvidence.AMBIGUOUS })
            return visualRetry("VISUAL_SEQUENCE_DIRECTION_UNVERIFIED")
        if (rows.any { it.type == ChatMessageType.UNKNOWN ||
                it.contentQuality == MessageContentQuality.FAILED ||
                (it.type == ChatMessageType.TEXT && !eligible(batch, it)) ||
                (it.direction == ChatMessageDirection.INCOMING &&
                    it.type in setOf(ChatMessageType.EMOJI, ChatMessageType.IMAGE,
                        ChatMessageType.VOICE, ChatMessageType.VIDEO) &&
                    !isolatedIncomingVisual(batch, it)) })
            return visualRetry("VISUAL_SEQUENCE_CONTENT_UNVERIFIED")
        val key = listOf(batch.windowSessionKey.orEmpty()) + rows.map { row ->
            listOf(row.observationRowIndex, row.bounds, row.type, row.direction,
                row.directionEvidence, row.contentQuality, row.stableLogicalMessageId,
                if (row.type == ChatMessageType.TEXT) row.effectiveContentRevision else "").joinToString("|")
        }
        return Admission(false, true, "CLASSIFIED_VISUAL_PENDING_CONTEXT",
            detail = "VISUAL_TAIL_NO_REPLYABLE_TEXT", visualProof = VisualDeferralProof(batch, key))
    }

    /**
     * UNKNOWN never becomes media or replyable text. Only a producer-proved failed content
     * read of the exact crop with confirmed row ownership and direction can use pre-send
     * deferral. Ordinary UNKNOWN and transport failures remain read-only.
     */
    private fun unreadableOcrAdmission(batch: ChatMessageBatch, rows: List<ChatMessage>): Admission {
        val blocked = visualRetry("LATEST_VISUAL_CONTENT_OR_DIRECTION_UNCONFIRMED")
        val latest = rows.firstOrNull() ?: return blocked
        val index = latest.observationRowIndex ?: return blocked
        if (batch.windowSessionKey.isNullOrBlank() || batch.observationBatchId.isBlank() ||
            batch.status != MessageReadStatus.SUCCESS || batch.truncated || !batch.coordinateSpaceReliable ||
            batch.ocrAdmissionDeferred || batch.ocrRetryableFailure || !batch.ocrAttempted ||
            batch.ocrFailedTargetCount != 0 || batch.ocrAttemptedTargetCount != batch.ocrTargets.size ||
            batch.ocrRecognizedTargetCount != batch.ocrAttemptedTargetCount ||
            latest.type != ChatMessageType.UNKNOWN || latest.content != null ||
            latest.contentQuality != MessageContentQuality.AMBIGUOUS ||
            latest.direction != ChatMessageDirection.INCOMING ||
            latest.directionEvidence == DirectionEvidence.AMBIGUOUS ||
            !batch.hasCompleteEffectiveTail(latest) || !batch.hasCompleteEffectiveMessageSequence() ||
            rows.any { it.direction == ChatMessageDirection.UNKNOWN ||
                it.directionEvidence == DirectionEvidence.AMBIGUOUS ||
                it.contentQuality == MessageContentQuality.FAILED }
        ) return blocked
        val row = batch.effectiveRows.singleOrNull { it.rowIndex == index } ?: return blocked
        if (row.rowBounds != latest.bounds || row.contentType != ChatMessageType.UNKNOWN ||
            row.direction != latest.direction || row.directionEvidence != latest.directionEvidence ||
            row.contentQuality != latest.contentQuality ||
            row.reason !in setOf(ChatMessageRowReason.FORMAL_MESSAGE_BODY,
                ChatMessageRowReason.OCR_SUPPLEMENTAL_TEXT_BODY)
        ) return blocked
        val target = batch.ocrTargets.singleOrNull { it.rowIndex == index } ?: return blocked
        if (!target.isMessageTextTarget || !target.bodyOwnershipConfirmed || target.rowBounds != latest.bounds ||
            target.bodyBounds.isEmpty || target.bodyBounds.left < latest.bounds.left ||
            target.bodyBounds.top < latest.bounds.top || target.bodyBounds.right > latest.bounds.right ||
            target.bodyBounds.bottom > latest.bounds.bottom ||
            target.explicitDirectionHint != ChatMessageDirection.INCOMING ||
            target.explicitDirectionEvidence == DirectionEvidence.AMBIGUOUS ||
            target.identityDirectionHint != ChatMessageDirection.INCOMING ||
            batch.ocrTargets.any { it.isMessageTextTarget &&
                rows.none { observed -> observed.observationRowIndex == it.rowIndex &&
                    observed.bounds == it.rowBounds } }
        ) return blocked
        if (index in batch.ocrTextProjectionsByRowIndex || batch.ocrLineCountByRowIndex[index] != 1) return blocked
        val tokens = batch.ocrTokensByRowIndex[index] ?: return blocked
        val candidate = OcrTextProjection.isolatedTextCandidate(tokens) ?: return blocked
        val marker = tokens.single { it.kind == OcrContentKind.PLACEHOLDER }
        val proof = marker.unreadableVisualEvidence ?: return blocked
        if (!proof.cropDigest.matches(Regex("[0-9a-f]{64}")) ||
            tokens.any { it.isolatedTextEvidence != null || it.regionalTextEvidence != null ||
                (it !== marker && it.unreadableVisualEvidence != null) }
        ) return blocked
        val raw = batch.ocrSampleTextByRowIndex[index] ?: return blocked
        if (tokens.joinToString("") { it.text }.trim() != raw.trim()) return blocked
        // The exact pixel digest stays in memory. Never retain hallucinated OCR words
        // in the stability key. Changed crop, failure kind, row or visit resets it.
        val key = listOf("UNREADABLE_OCR", batch.windowSessionKey.orEmpty(), proof.cropDigest,
            proof.failure.name, latest.stableLogicalMessageId, index.toString(), latest.bounds.toString(),
            target.bodyBounds.toString(), candidate.lineBounds.toString(), marker.symbolBounds.toString(),
            marker.visualRegions.toString()) + rows.map { observed ->
            listOf(observed.observationRowIndex, observed.bounds, observed.stableLogicalMessageId,
                observed.direction, observed.type, observed.contentQuality,
                if (observed.type == ChatMessageType.TEXT) observed.effectiveContentRevision else "").joinToString("|")
        }
        return Admission(false, true, "OCR_VISUAL_CONTENT_UNRESOLVED", detail = proof.failure.name,
            visualProof = VisualDeferralProof(batch, key))
    }

    // Legacy callers without a batch cannot upgrade AMBIGUOUS OCR evidence.
    fun eligible(message: ChatMessage): Boolean = message.isAiInputEligible &&
        message.directionEvidence != DirectionEvidence.AMBIGUOUS &&
        AiSafeConversationText.legacy(message.content) != null

    fun eligible(batch: ChatMessageBatch, message: ChatMessage): Boolean =
        AiSafeConversationText.visible(batch, message) != null

    fun assess(batch: ChatMessageBatch): Admission {
        if (batch.windowSessionKey.isNullOrBlank() || !batch.coordinateSpaceReliable) return retry("WINDOW_OR_GEOMETRY_UNCONFIRMED")
        if (batch.ocrAdmissionDeferred) return retry("MESSAGE_READ_INCOMPLETE", "OCR_ADMISSION_DEFERRED")
        if (batch.status !in setOf(MessageReadStatus.SUCCESS, MessageReadStatus.OCR_PARTIAL,
                MessageReadStatus.DIRECTION_UNKNOWN, MessageReadStatus.MESSAGE_TEXT_NOT_EXPOSED))
            return retry("MESSAGE_READ_INCOMPLETE", "READ_STATUS_${batch.status.name}")
        // Consume the adapter's effective sequence; no platform node/text classification here.
        val rows = batch.effectiveMessagesBottomToTop
        val latest = rows.firstOrNull()
            ?: return retry(
                if (batch.ocrTargets.isNotEmpty() && !batch.ocrAttempted) "MESSAGE_TEXT_PENDING_OCR"
                else "LATEST_MESSAGE_UNAVAILABLE",
                if (batch.ocrTargets.isNotEmpty() && !batch.ocrAttempted) "OCR_NOT_ATTEMPTED"
                else if (batch.effectiveRows.isNotEmpty()) "EFFECTIVE_PAYLOAD_UNCONFIRMED"
                else "NO_CONFIRMED_VISIBLE_MESSAGE"
            )
        if (batch.truncated) return retry("MESSAGE_LIST_TRUNCATED")
        if (!batch.isLatestEffectiveMessage(latest)) return retry("LATEST_EFFECTIVE_ROW_UNCONFIRMED")
        if (latest.type == ChatMessageType.UNKNOWN)
            return unreadableOcrAdmission(batch, rows)
        if (latest.direction == ChatMessageDirection.OUTGOING) {
            if (batch.rowClassifications.isNotEmpty() && latest.directionEvidence == DirectionEvidence.AMBIGUOUS)
                return retry("LATEST_TEXT_OR_DIRECTION_UNVERIFIED", "LATEST_DIRECTION_UNVERIFIED")
            return Admission(false, false, "LATEST_MESSAGE_OUTGOING")
        }
        var target = latest
        if (isolatedIncomingVisual(batch, latest)) {
            if (!batch.hasCompleteEffectiveTail(latest) || latest.observationRowIndex == null
            ) return visualRetry("VISUAL_TAIL_GEOMETRY_UNCONFIRMED")
            var newer = latest
            var selected: ChatMessage? = null
            for (row in rows.drop(1)) {
                if (!batch.areConsecutiveEffectiveMessages(newer, row))
                    return visualRetry("VISUAL_PREDECESSOR_GAP")
                if (row.direction == ChatMessageDirection.UNKNOWN ||
                    row.directionEvidence == DirectionEvidence.AMBIGUOUS)
                    return visualRetry("VISUAL_PREDECESSOR_DIRECTION_UNVERIFIED")
                if (row.direction == ChatMessageDirection.OUTGOING)
                    return visualDeferralAdmission(batch, rows)
                if (isolatedIncomingVisual(batch, row)) {
                    newer = row
                    continue
                }
                if (row.type != ChatMessageType.TEXT)
                    return visualRetry("VISUAL_PREDECESSOR_PAYLOAD_UNCONFIRMED")
                if (!eligible(batch, row))
                    return visualRetry("VISUAL_PREDECESSOR_${AiSafeConversationText.diagnosticRejectionReason(batch, row)}")
                selected = row
                break
            }
            target = selected ?: return visualDeferralAdmission(batch, rows)
        }
        if (target.type != ChatMessageType.TEXT) {
            // A classified chat slot with unresolved visual payload cannot finalize a visit.
            // Legacy callers retain the original unsupported-message decision.
            if (batch.rowClassifications.isNotEmpty())
                return visualRetry("LATEST_NON_TEXT_PAYLOAD_UNCONFIRMED")
            if (target.type in setOf(ChatMessageType.EMOJI, ChatMessageType.IMAGE,
                    ChatMessageType.VOICE, ChatMessageType.VIDEO) &&
                rows.drop(1).takeWhile { it.direction == ChatMessageDirection.INCOMING }
                    .any { it.type == ChatMessageType.TEXT }
            ) return visualRetry("LATEST_NON_TEXT_PAYLOAD_UNCONFIRMED")
            return Admission(false, false, "LATEST_MESSAGE_UNSUPPORTED")
        }
        if (!eligible(batch, target)) return retry("LATEST_TEXT_OR_DIRECTION_UNVERIFIED",
            AiSafeConversationText.diagnosticRejectionReason(batch, target))
        if (target.content!!.length > 2_000) return Admission(false, false, "LATEST_MESSAGE_EXCEEDS_CONTEXT_LIMIT")
        return Admission(true, false,
            if (target == latest) "LATEST_INCOMING_VERIFIED" else "INCOMING_TEXT_BEFORE_ISOLATED_VISUAL", target)
    }

    fun build(batch: ChatMessageBatch, visitToken: String = batch.windowSessionKey.orEmpty()): ConversationContext? {
        if (!assess(batch).accepted || visitToken.isBlank()) return null
        val key = batch.windowSessionKey.orEmpty()
        val messages = batch.effectiveMessagesBottomToTop.asReversed().mapNotNull { message ->
            AiSafeConversationText.visible(batch, message)?.let { safeText ->
                AiModelMessage(
                    if (message.direction == ChatMessageDirection.INCOMING) AiModelMessage.Role.USER else AiModelMessage.Role.ASSISTANT,
                    safeText.take(2_000)
                )
            }
        }.takeLast(30)
        return ConversationContext(key, key, messages, 0, 0, 0, true, currentWindowDraft = true)
    }
}
