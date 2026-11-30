package com.freedom.features.aireply

import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.features.aireply.domain.message.ChatMessageBatch
import com.freedom.features.aireply.domain.message.ChatMessageRowKind
import com.freedom.features.aireply.domain.message.ChatMessageRowReason
import com.freedom.features.aireply.domain.message.MessageReadStatus

/** Read-only trigger: no visible real message is not the same as an unreadable message. */
internal object PrivateDetailMessageSearchPolicy {
    fun hasNoVisibleMessage(batch: ChatMessageBatch): Boolean {
        if (batch.windowSessionKey.isNullOrBlank() || !batch.coordinateSpaceReliable ||
            batch.coordinateListBounds?.isEmpty != false || batch.truncated ||
            batch.ocrAttempted || batch.ocrAdmissionDeferred ||
            batch.messages.isNotEmpty() || batch.ocrTargets.isNotEmpty() ||
            batch.messageStructureEvidence.isNotEmpty() || batch.candidateRowCount != 0 ||
            batch.unexposedMessageTextViewCount != 0
        ) return false
        return when (batch.status) {
            MessageReadStatus.EMPTY_CONFIRMED ->
                batch.scannedRowCount == 0 && batch.rowClassifications.isEmpty()
            MessageReadStatus.MESSAGE_ROWS_UNRECOGNIZED ->
                batch.scannedRowCount > 0 && batch.rowClassifications.size == batch.scannedRowCount &&
                    batch.rowClassifications.sortedBy { it.rowIndex }.withIndex().all { (index, row) ->
                        row.rowIndex == index && (row.isConfirmedNonMessage ||
                            // An unresolved message-shaped row is not model input, but it also
                            // must not block the one bounded older-message search. Fresh reads
                            // after that search still decide whether OCR/message admission is safe.
                            row.kind == ChatMessageRowKind.UNKNOWN &&
                                row.reason == ChatMessageRowReason.UNRECOGNIZED_STRUCTURE)
                    }
            else -> false
        }
    }

    /** Reuse the established minimum safe list-swipe region; no physical trajectory here. */
    fun isSafeViewport(viewport: ScreenRect, list: ScreenRect): Boolean =
        !viewport.isEmpty && !list.isEmpty && viewport.width >= 240 && viewport.height >= 240 &&
            viewport.left >= list.left && viewport.top >= list.top &&
            viewport.right <= list.right && viewport.bottom <= list.bottom
}
