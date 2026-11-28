package com.freedom.features.aireply

import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.features.aireply.domain.message.*
import org.junit.Assert.*
import org.junit.Test

class M01EPrivateDetailMessageSearchTest {
    companion object {
        val listBounds = ScreenRect(0, 293, 720, 1359)

        // Redacted row projection of page_009.json from the actual device archive
        // Freedom-运行诊断与会话采集-20261129-005655-499.zip.
        // SHA256 7a6c166f73caff925104ba56d261d8421cd04092f599f10c61acb941b5da5a0e.
        // All four roots are non-message structures; no left avatar/formal body is exposed.
        fun cardOnlyBatch(key: String = "fixture-window"): ChatMessageBatch {
            val raw = listOf(ScreenRect(0, 293, 720, 304), ScreenRect(0, 304, 720, 989),
                ScreenRect(0, 989, 720, 1060), ScreenRect(0, 1060, 720, 1359))
            return ChatMessageBatch(MessageReadStatus.MESSAGE_ROWS_UNRECOGNIZED, key, emptyList(),
                4, 0, false, 1L, coordinateListBounds = listBounds,
                rowClassifications = raw.mapIndexed { i, bounds ->
                    ChatMessageRowClassification(i, bounds, ChatMessageRowKind.NON_MESSAGE,
                        ChatMessageRowReason.NO_CHAT_MESSAGE_OWNERSHIP)
                })
        }
    }

    @Test fun capturedCardOnlyViewportAndConfirmedEmptyViewportPermitSearch() {
        val batch = cardOnlyBatch()
        assertTrue(PrivateDetailMessageSearchPolicy.hasNoVisibleMessage(batch))
        assertTrue(PrivateDetailMessageSearchPolicy.hasNoVisibleMessage(batch.copy(
            status = MessageReadStatus.EMPTY_CONFIRMED, scannedRowCount = 0, rowClassifications = emptyList())))
    }

    @Test fun capturedPostScrollTextSlotsStopSearchEvenBeforeOcr() {
        // page_012.json: real text rows 0 and 1 were exposed only after manual scrolling.
        val raw = listOf(ScreenRect(0, 293, 720, 431), ScreenRect(0, 431, 720, 551))
        val before = cardOnlyBatch()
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

    @Test fun readFailureIsNotProofOfAbsentMessages() {
        val value = cardOnlyBatch()
        val row = value.rowClassifications.first()
        for (reason in listOf(ChatMessageRowReason.INCOMPLETE_STRUCTURE, ChatMessageRowReason.ROW_UNAVAILABLE,
            ChatMessageRowReason.UNRECOGNIZED_STRUCTURE, ChatMessageRowReason.ROW_NOT_VISIBLE)) {
            assertFalse(PrivateDetailMessageSearchPolicy.hasNoVisibleMessage(value.copy(
                rowClassifications = listOf(row.copy(kind = ChatMessageRowKind.UNKNOWN, reason = reason)) +
                    value.rowClassifications.drop(1))))
        }
        for (batch in listOf(value.copy(truncated = true), value.copy(coordinateSpaceReliable = false),
            value.copy(windowSessionKey = null), value.copy(coordinateListBounds = null),
            value.copy(rowClassifications = value.rowClassifications.dropLast(1)),
            value.copy(rowClassifications = value.rowClassifications.dropLast(1) + row),
            value.copy(status = MessageReadStatus.READ_FAILED), value.copy(status = MessageReadStatus.WINDOW_STALE),
            value.copy(ocrAttempted = true), value.copy(ocrAdmissionDeferred = true))) {
            assertFalse(PrivateDetailMessageSearchPolicy.hasNoVisibleMessage(batch))
        }
    }

    @Test fun swipeRegionMustBeUsableAndInsideFreshMessageList() {
        val list = listBounds
        assertTrue(PrivateDetailMessageSearchPolicy.isSafeViewport(list, list))
        assertTrue(PrivateDetailMessageSearchPolicy.isSafeViewport(ScreenRect(0, 400, 720, 1200), list))
        assertFalse(PrivateDetailMessageSearchPolicy.isSafeViewport(ScreenRect(0, 200, 720, 1200), list))
        assertFalse(PrivateDetailMessageSearchPolicy.isSafeViewport(ScreenRect(0, 400, 720, 1400), list))
        assertFalse(PrivateDetailMessageSearchPolicy.isSafeViewport(ScreenRect(0, 400, 200, 1200), list))
        assertFalse(PrivateDetailMessageSearchPolicy.isSafeViewport(ScreenRect(0, 400, 720, 500), list))
    }
}
