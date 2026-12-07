package com.freedom.features.aireply.privatemessages

import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.features.aireply.ports.ChatListCandidateSnapshot
import com.freedom.features.aireply.ports.ChatUnreadStatus
import com.freedom.features.aireply.ports.ChatSessionManagementPolicy

/** Private inbox row admission and traversal selection, owned by private messages. */
object PrivateMessageSessionSelectionPolicy {
    /** Private-inbox boundary semantics only. Keep the provider's original badge for
     * greeting-entry discovery and diagnostics; a system row never becomes a click target. */
    fun privateBoundaryReadStatus(candidate: ChatListCandidateSnapshot): ChatUnreadStatus? =
        when (candidate.selectionClass) {
            "PRIVATE_CHAT" -> candidate.unreadStatus
            "SYSTEM_ENTRY" -> ChatUnreadStatus.READ
            else -> null
        }

    fun isEligible(candidate: ChatListCandidateSnapshot): Boolean =
        candidate.selectionClass == "PRIVATE_CHAT" &&
            candidate.rowBoundsValid && candidate.intersectsViewport &&
            candidate.fullyInsideViewport && candidate.hasReadableName &&
            candidate.nameBoundsValid && candidate.nameBoundsIntersectViewport &&
            candidate.nameBoundsFullyInsideViewport &&
            candidate.nameBounds?.let { bounds ->
                bounds.left >= candidate.rowBounds.left && bounds.top >= candidate.rowBounds.top &&
                    bounds.right <= candidate.rowBounds.right && bounds.bottom <= candidate.rowBounds.bottom
            } == true &&
            candidate.hasReadablePreview && candidate.previewBoundsValid &&
            candidate.previewBoundsIntersectViewport && candidate.previewBoundsFullyInsideViewport &&
            candidate.previewBounds?.let { bounds ->
                bounds.left >= candidate.rowBounds.left && bounds.top >= candidate.rowBounds.top &&
                    bounds.right <= candidate.rowBounds.right && bounds.bottom <= candidate.rowBounds.bottom
            } == true

    /**
     * Returns display-name keys that identify more than one eligible row in the same snapshot.
     * A normalized display name is not a contact ID, so every row in a collision group must be
     * excluded rather than selecting the first row and silently collapsing the others.
     */
    fun ambiguousSessionIdentityKeys(
        candidates: List<ChatListCandidateSnapshot>
    ): Set<String> = candidates
        .asSequence()
        .filter(::isEligible)
        .groupBy { ChatSessionManagementPolicy.stableSessionKey(it) }
        .filter { (key, rows) ->
            key.isNotBlank() && rows.map { it.rowIndex }.distinct().size > 1
        }
        .keys

    /**
     * Only explicitly confirmed UNREAD rows may be opened.
     *
     * READ and UNKNOWN are both excluded: absence of an accessible unread marker is not proof
     * of unread status. The remaining confirmed-unread rows are ordered by physical screen
     * position, bottom-most first. This keeps unread eligibility separate from traversal order.
     */
    fun selectNext(
        candidates: List<ChatListCandidateSnapshot>,
        attemptedKeys: Set<String>,
        blockedIdentityKeys: Set<String> = emptySet(),
        interruptedReadKeys: Set<String> = emptySet()
    ): ChatListCandidateSnapshot? {
        val ambiguousKeys = ambiguousSessionIdentityKeys(candidates) + blockedIdentityKeys
        return ChatSessionManagementPolicy.orderBottomToTop(candidates)
            .asSequence()
            .filter(::isEligible)
            .filter {
                it.unreadStatus == ChatUnreadStatus.UNREAD ||
                    (it.unreadStatus == ChatUnreadStatus.READ && ChatSessionManagementPolicy.stableSessionKey(it) in interruptedReadKeys)
            }
            .firstOrNull {
                val key = ChatSessionManagementPolicy.stableSessionKey(it)
                key !in attemptedKeys && key !in ambiguousKeys
            }
    }

}
