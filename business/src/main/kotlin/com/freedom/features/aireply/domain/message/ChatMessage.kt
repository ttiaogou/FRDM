package com.freedom.features.aireply.domain.message

import com.freedom.core.accessibility.api.ScreenRect

/** Direction is UNKNOWN whenever the adapter cannot distinguish a sender reliably. */
enum class ChatMessageDirection {
    INCOMING,
    OUTGOING,
    UNKNOWN
}

enum class ChatMessageType {
    TEXT,
    IMAGE,
    EMOJI,
    VOICE,
    VIDEO,
    DYNAMIC_CARD,
    INTERACTIVE_CARD,
    /** Legacy generic card value retained for older callers and stored observations. */
    CARD,
    SYSTEM,
    UNKNOWN
}


/** Row ownership is independent from the payload type, direction and OCR quality. */
enum class ChatMessageRowKind {
    CHAT_MESSAGE, NON_MESSAGE, UNKNOWN
}

enum class ChatMessageRowReason {
    FORMAL_MESSAGE_BODY, OCR_SUPPLEMENTAL_TEXT_BODY, CLASSIFIED_MEDIA_BODY,
    ROW_UNAVAILABLE, ROW_NOT_VISIBLE, INCOMPLETE_STRUCTURE,
    UNRECOGNIZED_STRUCTURE, NO_CHAT_MESSAGE_OWNERSHIP
}

/** One bounded raw-list observation. No message text, Android node, contact ID or send authority.
 * Null direction/type/quality means not applicable to a positively classified non-message row.
 * UNKNOWN ownership is not permission to skip the row or to use it as model input.
 */
data class ChatMessageRowClassification(
    val rowIndex: Int,
    val rowBounds: ScreenRect?,
    val kind: ChatMessageRowKind,
    val reason: ChatMessageRowReason,
    val contentType: ChatMessageType? = null,
    val direction: ChatMessageDirection? = null,
    val directionEvidence: DirectionEvidence? = null,
    val contentQuality: MessageContentQuality? = null
) {
    /** Complete structure with no message ownership is sufficient; auxiliary subtype is irrelevant. */
    val isConfirmedNonMessage: Boolean get() =
        kind == ChatMessageRowKind.NON_MESSAGE && reason == ChatMessageRowReason.NO_CHAT_MESSAGE_OWNERSHIP
}

/** Content trust is independent from whether a message row was structurally parsed. */
enum class MessageContentQuality {
    /** Text admitted for model input after the message-read structural checks. */
    VERIFIED,
    /** Legacy state for callers that have not admitted text for model input. */
    UNVERIFIED,
    /** Competing OCR evidence or unresolved visual symbols make the meaning ambiguous. */
    AMBIGUOUS,
    /** No usable text could be recovered. */
    FAILED
}

enum class DirectionEvidence {
    EXPLICIT_LAYOUT_HINT,
    LAYOUT_ID_AND_HIERARCHY,
    BUBBLE_GEOMETRY,
    BUBBLE_AND_AVATAR_GEOMETRY,
    AMBIGUOUS
}

enum class MessageDirectionDiagnosticReason {
    COORDINATE_SPACE_UNRELIABLE,
    BUBBLE_NOT_FOUND,
    CENTER_BAND,
    AVATAR_SIDE_CONFLICT,
    GEOMETRY_INVALID
}

/** Geometry-only diagnostics; deliberately contains no message or contact text. */
data class ChatMessageDirectionDiagnostic(
    val rowIndex: Int,
    val rowBounds: ScreenRect,
    val bubbleBounds: ScreenRect?,
    val avatarBounds: ScreenRect?,
    val bubbleCenterRatio: Float?,
    val avatarCenterRatio: Float?,
    val reason: MessageDirectionDiagnosticReason
) {
    override fun toString(): String =
        "row=$rowIndex,rowBounds=$rowBounds,bubbleBounds=$bubbleBounds," +
            "avatarBounds=$avatarBounds,bubbleCenterRatio=$bubbleCenterRatio," +
            "avatarCenterRatio=$avatarCenterRatio,reason=$reason"
}

enum class MessageReadStatus {
    /** At least one message was extracted and at least one sender direction was confirmed. */
    SUCCESS,
    /** Messages were extracted, but every sender direction remains ambiguous. */
    DIRECTION_UNKNOWN,
    /** OCR was attempted for message rows, but every attempted target failed. */
    OCR_FAILED,
    /** OCR returned some usable text but at least one attempted target failed. */
    OCR_PARTIAL,
    /** The canonical message list is valid and exposes no visible rows. */
    EMPTY_CONFIRMED,
    /** Visible row roots exist, but none could be interpreted as a message. */
    MESSAGE_ROWS_UNRECOGNIZED,
    /** A Momo message body View was located, but it exposes neither text nor a description. */
    MESSAGE_TEXT_NOT_EXPOSED,
    PAGE_NOT_CONFIRMED,
    WINDOW_STALE,
    MESSAGE_LIST_UNAVAILABLE,
    READ_FAILED
}



/** Structural-only evidence for a visible message row; never contains message text or identity. */
data class ChatMessageStructureEvidence(
    val rowIndex: Int,
    val rowBounds: ScreenRect,
    val bodyViewId: String,
    val bodyViewClass: String,
    val bubbleBounds: ScreenRect?,
    val avatarBounds: ScreenRect?
) {
    override fun toString(): String =
        "row=$rowIndex,rowBounds=$rowBounds,bodyViewId=$bodyViewId," +
            "bodyViewClass=$bodyViewClass,bubbleBounds=$bubbleBounds,avatarBounds=$avatarBounds"
}

/** Geometry-only target used to read a custom-drawn message body with local on-device OCR. */
data class ChatMessageOcrTarget(
    val rowIndex: Int,
    val rowBounds: ScreenRect,
    val bodyBounds: ScreenRect,
    val bubbleBounds: ScreenRect?,
    val avatarBounds: ScreenRect?,
    val timeHint: String? = null,
    /** Direction resolved from Momo avatar-container IDs after same-message-root validation. */
    val explicitDirectionHint: ChatMessageDirection? = null,
    val explicitDirectionEvidence: DirectionEvidence = DirectionEvidence.EXPLICIT_LAYOUT_HINT,
    /** Row-level structure captured from the same message_root as the OCR body. */
    val structureSignature: String? = null,
    /** Neighbor signature is assigned after the complete visible batch has been collected. */
    val neighborSignature: String? = null,
    /** Identity-only direction evidence shared by structural and OCR observations. */
    val identityDirectionHint: ChatMessageDirection? = null,
    /** Classification probes are UI evidence only and must never become message text. */
    val classificationOnly: Boolean = false,
    /** The adapter proved body ownership and same-root sender layout; not a send permit. */
    val bodyOwnershipConfirmed: Boolean = false
) {
    /** 正文映射统一使用此契约；旧分类目标继续禁止成为正文，普通目标默认可读。 */
    val isMessageTextTarget: Boolean get() = !classificationOnly

    override fun toString(): String =
        "ChatMessageOcrTarget(rowIndex=$rowIndex,rowBounds=$rowBounds," +
            "bodyBounds=$bodyBounds,bubbleBounds=$bubbleBounds,avatarBounds=$avatarBounds)"
}

/**
 * A short-lived, in-memory message observation. [content] must never be logged or persisted by
 * default. The ID is a one-way content fingerprint, not a server-provided message identifier.
 */
data class ChatMessage(
    val id: String,
    val direction: ChatMessageDirection,
    val type: ChatMessageType,
    val content: String?,
    val bounds: ScreenRect,
    val directionEvidence: DirectionEvidence,
    val contentQuality: MessageContentQuality = MessageContentQuality.VERIFIED,
    val logicalMessageId: String? = null,
    val contentRevision: String? = null,
    val observationRowIndex: Int? = null
) {
    val stableLogicalMessageId: String
        get() = logicalMessageId ?: id

    val effectiveContentRevision: String
        get() = contentRevision ?: ChatMessageIdentity.contentRevision(content)
    val isTextMessage: Boolean
        get() = type == ChatMessageType.TEXT && !content.isNullOrBlank()

    /** Only verified text may be used as automatic-reply context. */
    val isAiInputEligible: Boolean
        get() = isTextMessage && contentQuality == MessageContentQuality.VERIFIED &&
            direction != ChatMessageDirection.UNKNOWN

    override fun toString(): String =
        "ChatMessage(id=$id,direction=$direction,type=$type,content=[REDACTED]," +
            "bounds=$bounds,directionEvidence=$directionEvidence)"
}

/**
 * A bounded snapshot of currently visible messages only. It is not a complete conversation
 * history and does not imply that older messages have been loaded from the target app.
 */
data class ChatMessageBatch(
    val status: MessageReadStatus,
    val windowSessionKey: String?,
    val messages: List<ChatMessage>,
    val scannedRowCount: Int,
    val candidateRowCount: Int,
    val truncated: Boolean,
    val capturedAtMillis: Long,
    val textEvidenceNodeCount: Int = 0,
    val descriptionEvidenceNodeCount: Int = 0,
    val unrecognizedRowCount: Int = 0,
    val coordinateSpaceReliable: Boolean = true,
    val coordinateRootBounds: ScreenRect? = null,
    val coordinateListBounds: ScreenRect? = null,
    val directionDiagnostics: List<ChatMessageDirectionDiagnostic> = emptyList(),
    val unexposedMessageTextViewCount: Int = 0,
    val messageStructureEvidence: List<ChatMessageStructureEvidence> = emptyList(),
    val messageListUnavailableReason: String? = null,
    /** Geometry-only OCR targets; no screenshot or recognized text is retained in this field. */
    val ocrTargets: List<ChatMessageOcrTarget> = emptyList(),
    val ocrAttempted: Boolean = false,
    val ocrAttemptedTargetCount: Int = 0,
    val ocrRecognizedTargetCount: Int = 0,
    val ocrFailedTargetCount: Int = 0,
    val ocrCaptureDescription: String? = null,
    val ocrFailureReason: String? = null,
    /**
     * Temporary validation payload. Populated only by explicitly enabled debug builds,
     * consumed after active-window revalidation, and intentionally omitted from toString/summary.
     */
    /** Null means debug OCR logging is disabled; an empty map means enabled with no recognized text. */
    val ocrDebugTextByRowIndex: Map<Int, String>? = null,
    /** Independent engine outputs are retained only for temporary local Debug validation. */
    val ocrDebugChineseTextByRowIndex: Map<Int, String>? = null,
    val ocrDebugLatinTextByRowIndex: Map<Int, String>? = null,
    /** Local-only file references for explicit session sample collection. */
    val sampleScreenshotPath: String? = null,
    val sampleCropPathsByRowIndex: Map<Int, String> = emptyMap(),
    /** Raw recognition output is retained only in the explicit local OCR sample archive. */
    val ocrSampleTextByRowIndex: Map<Int, String> = emptyMap(),
    /** Plugin confidence values are diagnostics, not verified recognition accuracy. */
    val ocrConfidenceByRowIndex: Map<Int, Float> = emptyMap(),
    val ocrLineCountByRowIndex: Map<Int, Int> = emptyMap(),
    /** Physical last raw row proof. Retained unchanged for strict send confirmation. */
    val completeTailRowBounds: ScreenRect? = null,
    val observationBatchId: String = "",
    val windowSnapshotSignature: String = "",
    /** Ephemeral OCR evidence. Excluded from summary, logs and AI input until a later stage. */
    val ocrTokensByRowIndex: Map<Int, List<OcrContentToken>> = emptyMap(),
    /** P2 text evidence only. P0 admission and message content are intentionally unchanged. */
    val ocrTextProjectionsByRowIndex: Map<Int, OcrTextProjection> = emptyMap(),
    /** Process OCR worker still occupied; no OCR was attempted and no result may be consumed. */
    val ocrAdmissionDeferred: Boolean = false,
    /** OCR transport/plugin was temporarily unavailable; do not consume the batch as terminal. */
    val ocrRetryableFailure: Boolean = false,
    /** Raw-index classifications, including confirmed non-messages and unconfirmed slots. */
    val rowClassifications: List<ChatMessageRowClassification> = emptyList(),
    /** Complete last positively identified chat row. Observation coverage is checked separately.
     * Separate from the physical-last-row proof used by send confirmation.
     */
    val completeEffectiveTailRowBounds: ScreenRect? = null
) {
    /** Only positively identified chat rows belong to the business sequence.
     * Original raw indices are retained for OCR and observation coverage, never renumbered.
     */
    val effectiveRows: List<ChatMessageRowClassification>
        get() = positiveMessageRows(rowClassifications)

    /** Legacy adapters/tests without classified rows retain their original contract. */
    val effectiveTailRowBounds: ScreenRect?
        get() = if (rowClassifications.isEmpty()) completeTailRowBounds else completeEffectiveTailRowBounds

    private fun confirmedRow(message: ChatMessage): ChatMessageRowClassification? =
        rowClassifications.singleOrNull { it.rowIndex == message.observationRowIndex }
            ?.takeIf { it.kind == ChatMessageRowKind.CHAT_MESSAGE && it.rowBounds == message.bounds }

    fun hasConfirmedChatRow(message: ChatMessage): Boolean {
        if (rowClassifications.isEmpty()) return true
        val row = confirmedRow(message) ?: return false
        if (message !in messages || message.type == ChatMessageType.SYSTEM ||
            messages.count { it.observationRowIndex == message.observationRowIndex } != 1) return false
        // Structural-only media may still use the existing independent geometry fallback.
        // OCR-enriched classification, however, must agree with the parsed payload. A
        // conflict downgraded to UNKNOWN by the merge must not re-enter model context.
        val ocrBacked = ocrAttempted && ocrTargets.any {
            it.isMessageTextTarget && it.rowIndex == row.rowIndex && it.rowBounds == row.rowBounds
        }
        if (ocrBacked && row.direction != null && row.direction != message.direction) return false
        if (row.direction != null && row.direction != ChatMessageDirection.UNKNOWN &&
            row.direction != message.direction) return false
        if (ocrBacked && row.contentType != null && row.contentType != message.type) return false
        return true
    }

    /**
     * Structural evidence for a failed OCR content read, not a deferral, reply or UI permit.
     * Consume the existing confirmed row and OCR target; only this evidence owner interprets
     * the classified body reason and requires all text targets to belong to effective rows.
     */
    fun confirmedUnreadableOcrBody(message: ChatMessage): ChatMessageOcrTarget? {
        val index = message.observationRowIndex ?: return null
        val row = confirmedRow(message) ?: return null
        if (!hasConfirmedChatRow(message) || message.type != ChatMessageType.UNKNOWN ||
            row.contentType != ChatMessageType.UNKNOWN || row.direction != message.direction ||
            row.directionEvidence != message.directionEvidence || row.contentQuality != message.contentQuality ||
            row.reason !in setOf(ChatMessageRowReason.FORMAL_MESSAGE_BODY,
                ChatMessageRowReason.OCR_SUPPLEMENTAL_TEXT_BODY)
        ) return null
        val target = ocrTargets.singleOrNull { it.rowIndex == index } ?: return null
        val rows = effectiveMessagesBottomToTop
        if (!target.isMessageTextTarget || !target.bodyOwnershipConfirmed || target.rowBounds != message.bounds ||
            target.bodyBounds.isEmpty || target.bodyBounds.left < message.bounds.left ||
            target.bodyBounds.top < message.bounds.top || target.bodyBounds.right > message.bounds.right ||
            target.bodyBounds.bottom > message.bounds.bottom ||
            target.explicitDirectionHint != ChatMessageDirection.INCOMING ||
            target.explicitDirectionEvidence == DirectionEvidence.AMBIGUOUS ||
            target.identityDirectionHint != ChatMessageDirection.INCOMING ||
            ocrTargets.any { it.isMessageTextTarget &&
                rows.none { observed -> observed.observationRowIndex == it.rowIndex &&
                    observed.bounds == it.rowBounds } }
        ) return null
        return target
    }

    /** Use the same parsed payloads; do not copy, renumber or synthesize missing messages. */
    val effectiveMessagesBottomToTop: List<ChatMessage>
        get() = messagesBottomToTop.filter(::hasConfirmedChatRow)

    /** Latest means latest positively identified chat row, not the last UI item.
     * A separate observation-coverage check still prevents unread/unresolved rows from
     * silently promoting older text. Auxiliary geometry never participates.
     */
    fun isLatestEffectiveMessage(message: ChatMessage): Boolean {
        if (rowClassifications.isEmpty()) return true
        if (!hasConfirmedChatRow(message)) return false
        val row = confirmedRow(message) ?: return false
        if (effectiveRows.lastOrNull() != row || message.bounds.isEmpty) return false
        return hasResolvedEffectiveTailOwnership()
    }

    /** Observation coverage for decisions that require the latest message. It is not a
     * prerequisite to reading a positively identified body's pixels. Complete non-target
     * rows need no subtype; a genuinely missing or unresolved observation remains a barrier.
     * Legacy unclassified batches retain their existing behavior.
     */
    fun hasResolvedEffectiveTailOwnership(): Boolean {
        if (rowClassifications.isEmpty()) return true
        val tail = effectiveRows.lastOrNull() ?: return false
        val lastRaw = rowClassifications.maxOf { it.rowIndex }
        return hasResolvedObservationRange(rowClassifications, tail.rowIndex, lastRaw)
    }

    /** Full geometry and latest ownership in the same effective sequence, for visual
     * context and strict send proof. Non-target row geometry is never a message bound.
     */
    fun hasCompleteEffectiveTail(message: ChatMessage): Boolean =
        effectiveTailRowBounds == message.bounds && !message.bounds.isEmpty &&
            effectiveMessagesBottomToTop.firstOrNull() == message && isLatestEffectiveMessage(message)

    /** Adjacency is defined by the ordered real-message sequence.
     * Observation gaps and unresolved ownership are read failures, not message positions.
     */
    fun areConsecutiveEffectiveMessages(newer: ChatMessage, older: ChatMessage): Boolean {
        val newerIndex = newer.observationRowIndex ?: return false
        val olderIndex = older.observationRowIndex ?: return false
        if (olderIndex < 0 || newerIndex <= olderIndex || newer.bounds.isEmpty ||
            older.bounds.isEmpty || older.bounds.bottom > newer.bounds.top) return false
        if (rowClassifications.isEmpty()) return olderIndex == newerIndex - 1
        if (!hasConfirmedChatRow(newer) || !hasConfirmedChatRow(older)) return false
        val newerRow = confirmedRow(newer) ?: return false
        val olderRow = confirmedRow(older) ?: return false
        val rows = effectiveRows
        val olderPosition = rows.indexOf(olderRow)
        if (olderPosition < 0 || rows.getOrNull(olderPosition + 1) != newerRow) return false
        return hasResolvedObservationRange(rowClassifications, olderIndex, newerIndex)
    }

    /** Completeness of real-message payloads and completeness of the observation are separate. */
    fun hasCompleteEffectiveMessageSequence(): Boolean {
        if (rowClassifications.isEmpty()) return true
        val rows = effectiveRows
        val observed = effectiveMessagesBottomToTop
        val first = rowClassifications.minOf { it.rowIndex }
        val last = rowClassifications.maxOf { it.rowIndex }
        return rows.isNotEmpty() && hasResolvedObservationRange(rowClassifications, first, last) &&
            orderedNonOverlapping(rows) && observed.size == rows.size &&
            observed.asReversed().zip(rows).all { (message, row) -> confirmedRow(message) == row }
    }

    val effectiveObservationBatchId: String
        get() = observationBatchId.ifBlank { "${windowSessionKey.orEmpty()}@${capturedAtMillis}" }
    /** Backward-compatible name, but still enforces the automatic-input quality gate. */
    val latestIncomingMessage: ChatMessage?
        get() = aiInputMessages.asReversed().firstOrNull {
            it.direction == ChatMessageDirection.INCOMING
        }

    /** The only message collection permitted as automatic AI context. */
    val aiInputMessages: List<ChatMessage>
        get() = messages.filter { hasConfirmedChatRow(it) && it.isAiInputEligible }

    /**
     * Visible messages ordered from the bottom of the chat viewport to the top.
     * MomoChatMessageReader and ChatMessageParser currently emit top-to-bottom order;
     * calculating this view explicitly prevents downstream reply schedulers from silently
     * processing only the last incoming item.
     */
    val messagesBottomToTop: List<ChatMessage>
        get() = messages.withIndex()
            .sortedWith(
                compareByDescending<IndexedValue<ChatMessage>> { it.value.bounds.top }
                    .thenByDescending { it.index }
            )
            .map { it.value }

    /** Eligible incoming text in the requested bottom-to-top processing order. */
    val aiInputMessagesBottomToTop: List<ChatMessage>
        get() = effectiveMessagesBottomToTop.filter(ChatMessage::isAiInputEligible)

    /** Incoming, verified text only; this is the ordered work queue for any future reply sender. */
    val incomingMessagesBottomToTop: List<ChatMessage>
        get() = aiInputMessagesBottomToTop.filter {
            it.direction == ChatMessageDirection.INCOMING
        }

    val latestIncomingTextMessage: ChatMessage?
        get() = aiInputMessages.asReversed().firstOrNull {
            it.direction == ChatMessageDirection.INCOMING
        }

    fun summary(): String {
        val incoming = messages.count { it.direction == ChatMessageDirection.INCOMING }
        val outgoing = messages.count { it.direction == ChatMessageDirection.OUTGOING }
        val unknownDirection = messages.count { it.direction == ChatMessageDirection.UNKNOWN }
        val text = messages.count { it.type == ChatMessageType.TEXT }
        val unsupported = messages.size - text
        val verified = messages.count { it.isTextMessage && it.contentQuality == MessageContentQuality.VERIFIED }
        val unverified = messages.count { it.isTextMessage && it.contentQuality == MessageContentQuality.UNVERIFIED }
        val ambiguous = messages.count { it.isTextMessage && it.contentQuality == MessageContentQuality.AMBIGUOUS }
        return "状态=$status；可见消息=${messages.size}；对方=$incoming；自己=$outgoing；" +
            "方向不明=$unknownDirection；文字=$text；可信文字=$verified；单引擎未验证=$unverified；内容歧义=$ambiguous；非文字/系统=$unsupported；" +
            "扫描行=$scannedRowCount；候选行=$candidateRowCount；未解析行=$unrecognizedRowCount；" +
            "文本证据节点=$textEvidenceNodeCount；描述证据节点=$descriptionEvidenceNodeCount" +
            "；未暴露正文的消息 View=$unexposedMessageTextViewCount" +
            (messageListUnavailableReason?.takeIf { it.isNotBlank() }?.let { "；列表不可用原因=$it" } ?: "") +
            (if (messageStructureEvidence.isNotEmpty()) {
                "；结构消息行=${messageStructureEvidence.size}"
            } else "") +
            (if (rowClassifications.isNotEmpty()) {
                "；消息行分类：聊天=${rowClassifications.count { it.kind == ChatMessageRowKind.CHAT_MESSAGE }}" +
                    "；非消息=${rowClassifications.count { it.isConfirmedNonMessage }}" +
                    "；待核实=${rowClassifications.count { it.kind == ChatMessageRowKind.UNKNOWN }}" +
                    "；有效序列槽位=${effectiveRows.size}；有效末行=${if (effectiveTailRowBounds == null) "未确认" else "已确认"}"
            } else "") +
            (if (ocrTargets.isNotEmpty()) "；OCR候选区域=${ocrTargets.size}" else "") +
            (if (ocrAttempted) {
                val attempted = ocrAttemptedTargetCount.coerceAtLeast(0)
                val yield = if (attempted == 0) null else
                    ocrRecognizedTargetCount.coerceAtLeast(0) * 100.0 / attempted
                val confidenceValues = ocrConfidenceByRowIndex.values.filter { it.isFinite() && it in 0f..1f }
                val meanConfidence = confidenceValues.takeIf { it.isNotEmpty() }?.average()
                "；OCR已识别区域=$ocrRecognizedTargetCount；OCR失败区域=$ocrFailedTargetCount" +
                    "；OCR非空输出率=${yield?.let { String.format(java.util.Locale.US, "%.1f%%", it) } ?: "N/A"}" +
                    "；OCR平均置信度=${meanConfidence?.let { String.format(java.util.Locale.US, "%.3f", it) } ?: "N/A"}"
            } else "") +
            (ocrCaptureDescription?.takeIf { it.isNotBlank() }?.let { "；OCR截图路径=$it" } ?: "") +
            (ocrFailureReason?.takeIf { it.isNotBlank() }?.let { "；OCR状态=$it" } ?: "") +
            (if (truncated) "；扫描达到上限" else "") +
            (if (coordinateRootBounds != null || coordinateListBounds != null) {
                "；坐标空间=${if (coordinateSpaceReliable) "一致" else "异常/方向已降级"}" +
                    "；Root=$coordinateRootBounds；RecyclerView=$coordinateListBounds"
            } else "") +
            (if (directionDiagnostics.isNotEmpty()) {
                "；方向诊断=${directionDiagnostics.take(4).joinToString(" || ")}"
            } else "")
    }

    override fun toString(): String =
        "ChatMessageBatch(status=$status,windowSessionKey=$windowSessionKey," +
            "messages=${messages.size},summary=${summary()},capturedAtMillis=$capturedAtMillis)"

    companion object {
        /**
         * Resolve the last effective chat row from the same raw observation used for OCR.
         * The adapter supplies the existing full-row geometry/content-size proof for candidate
         * rows, not a guessed tail based on the list of successful OCR results.
         */
        fun resolveCompleteEffectiveTail(
            rows: List<ChatMessageRowClassification>,
            lastRawIndex: Int,
            completeChatRows: Map<Int, ScreenRect>,
            listBounds: ScreenRect,
            coordinateSpaceReliable: Boolean
        ): ScreenRect? {
            if (!coordinateSpaceReliable || listBounds.isEmpty || lastRawIndex < 0) return null
            val tail = positiveMessageRows(rows).lastOrNull() ?: return null
            val bounds = tail.rowBounds ?: return null
            if (bounds.isEmpty || completeChatRows[tail.rowIndex] != bounds) return null
            if (rows.maxOf { it.rowIndex } != lastRawIndex ||
                !hasResolvedObservationRange(rows, tail.rowIndex, lastRawIndex)) return null
            if (bounds.left < listBounds.left || bounds.top < listBounds.top ||
                bounds.right > listBounds.right || bounds.bottom > listBounds.bottom) return null
            return bounds
        }

        private fun positiveMessageRows(rows: List<ChatMessageRowClassification>) =
            rows.filter { it.kind == ChatMessageRowKind.CHAT_MESSAGE }.sortedBy { it.rowIndex }

        /** Raw indices prove that collection did not omit/duplicate a slot. They do not
         * define business adjacency or require auxiliary layout/subtype/geometry matching.
         * Complete generic non-message observations are resolved without any subtype contract.
         */
        private fun hasResolvedObservationRange(
            rows: List<ChatMessageRowClassification>, first: Int, last: Int
        ): Boolean {
            if (first < 0 || last < first) return false
            val count = last.toLong() - first + 1
            if (count > rows.size) return false
            val interval = rows.filter { it.rowIndex in first..last }.sortedBy { it.rowIndex }
            // Check coverage independently from message membership. Non-target slots are
            // not business positions, but cannot hide a missing/duplicated observation.
            if (interval.size.toLong() != count || interval.withIndex().any { (offset, row) ->
                    row.rowIndex.toLong() != first.toLong() + offset
                }) return false
            return interval.all { row ->
                when (row.kind) {
                    ChatMessageRowKind.CHAT_MESSAGE -> true
                    ChatMessageRowKind.NON_MESSAGE -> row.isConfirmedNonMessage
                    ChatMessageRowKind.UNKNOWN -> false
                }
            }
        }

        private fun orderedNonOverlapping(rows: List<ChatMessageRowClassification>): Boolean =
            rows.all { it.rowBounds?.isEmpty == false } &&
                rows.zipWithNext().all { (older, newer) ->
                    older.rowBounds!!.bottom <= newer.rowBounds!!.top
                }
    }
}
