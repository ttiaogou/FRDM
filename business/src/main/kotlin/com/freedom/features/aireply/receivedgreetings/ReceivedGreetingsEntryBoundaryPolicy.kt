package com.freedom.features.aireply.receivedgreetings

import com.freedom.features.aireply.ports.ChatPageKind
import com.freedom.features.aireply.ports.ChatPageSnapshot
import com.freedom.features.aireply.ports.ChatSessionManagementPolicy

/** Physical-list boundary evidence for received-greetings entry discovery. */
object ReceivedGreetingsEntryBoundaryPolicy {
    /** Greeting discovery uses physical list evidence, never unread status or reply quota. */
    fun greetingSearchBoundaryEvidence(snapshot: ChatPageSnapshot, toTop: Boolean): Boolean? {
        if (snapshot.pageKind != ChatPageKind.CHAT_LIST || snapshot.chatListExtractionTruncated ||
            snapshot.chatListInvalidRowBoundsCount != 0 || snapshot.chatListViewport?.isEmpty != false ||
            snapshot.windowGeneration <= 0L || snapshot.windowIdentityKey() == null ||
            snapshot.chatListCandidates.none {
                ChatSessionManagementPolicy.isCompleteBoundaryEvidence(it, snapshot.chatListViewport)
            }
        ) return null
        val canScroll = if (toTop) snapshot.chatListCanScrollBackward else snapshot.chatListCanScrollForward
        if (canScroll == true) return false
        val collection = ChatSessionManagementPolicy.physicalCollectionBoundaryEvidence(snapshot, toTop)
        if (collection != null) return collection
        if (snapshot.chatListCollectionRowCount != null || snapshot.chatListVisibleCollectionRows.isNotEmpty()) return null
        val opposite = if (toTop) snapshot.chatListCanScrollForward else snapshot.chatListCanScrollBackward
        return if (canScroll == false && opposite == true) true else null
    }
}
