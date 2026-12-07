package com.freedom.adapters.social.momo.receivedgreetings

import com.freedom.adapters.social.momo.shared.session.MomoChatListSessionPolicy
import com.freedom.features.aireply.ports.ChatPageSnapshot
import com.freedom.features.aireply.ports.ChatSessionManagementPolicy

/** Greeting-entry viewport evidence; it does not authorize a search gesture. */
internal object MomoReceivedGreetingsEntryViewportEvidence {
    fun receivedGreetingsEntrySearchViewportFingerprint(snapshot: ChatPageSnapshot): String {
        if (snapshot.chatListExtractionTruncated || snapshot.chatListInvalidRowBoundsCount != 0 ||
            snapshot.chatListViewport?.isEmpty != false || snapshot.windowIdentityKey() == null
        ) return ""
        val rowKeys = snapshot.chatListCandidates.filter { candidate ->
            candidate.rowVisibleToUser && candidate.intersectsViewport &&
                MomoChatListSessionPolicy.hasValidBounds(candidate.rowBounds)
        }.joinToString("|") { candidate ->
            // Preserve the existing redacted identity/geometry signal for movement.
            val identity = ChatSessionManagementPolicy.stableSessionKey(candidate)
                .ifBlank { candidate.structuralKey() }
            "$identity@${candidate.rowBounds.left},${candidate.rowBounds.top}," +
                "${candidate.rowBounds.right},${candidate.rowBounds.bottom}"
        }
        if (rowKeys.isBlank()) return ""
        val rows = ChatSessionManagementPolicy.validatedCollectionRows(snapshot)
        return "${snapshot.windowIdentityKey()}|${snapshot.chatListViewport}|" +
            "${snapshot.chatListCollectionRowCount}:${rows?.firstOrNull()}:${rows?.lastOrNull()}:" +
            "${snapshot.chatListCanScrollForward}:${snapshot.chatListCanScrollBackward}|$rowKeys"
    }
}
