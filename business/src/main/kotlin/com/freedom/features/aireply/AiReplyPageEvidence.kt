package com.freedom.features.aireply

import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.api.WindowRef
import com.freedom.features.aireply.ports.ChatSessionManagementPolicy
import com.freedom.features.aireply.ports.ChatHeaderMatchMode
import com.freedom.features.conversation.domain.contact.ContactRowIdentity
import com.freedom.features.conversation.domain.contact.ContactIdentityConfidence
import com.freedom.core.accessibility.events.SelfNavigationTransition
import com.freedom.features.aireply.ports.ChatPageKind
import com.freedom.features.aireply.ports.ChatPageSnapshot

/** Shared destination evidence for a normal handoff or a recovery checkpoint.
 * This predicate neither verifies consecutive samples nor admits any task or UI operation.
 */
internal fun isConfirmedPrivateInboxRoute(
    observation: ObservationResult,
    inspection: ChatPageSnapshot,
    expectedPackage: String,
    matchedRouteId: String?,
    expectedRouteId: String
): Boolean =
    observation.status == ObservationStatus.CONFIRMED_PAGE &&
        inspection.packageName == expectedPackage &&
        inspection.pageKind == ChatPageKind.CHAT_LIST &&
        matchedRouteId == expectedRouteId

/** Pure page evidence only. No fresh reads, cache updates, task leases or recovery scheduling. */
internal fun recoveryStructuralKey(snapshot: ChatPageSnapshot): String = listOf(
    snapshot.packageName, snapshot.pageKind.name, snapshot.scannedNodeCount,
    snapshot.messageListCount, snapshot.editableInputCount, snapshot.sendActionCount,
    snapshot.messageRelatedViewIdCount, snapshot.hasChatTab,
    snapshot.messageListTarget?.expectedViewId.orEmpty(),
    snapshot.messageListTarget?.expectedClassName.orEmpty(),
    snapshot.chatListViewport?.toString().orEmpty(), snapshot.chatListCandidates.size
).joinToString("|")

internal fun isMessageViewportPositionedAgainstTab(
    snapshot: ChatPageSnapshot,
    tabBounds: ScreenRect,
    displayBounds: ScreenRect
): Boolean {
    val viewport = snapshot.chatListViewport ?: return false
    if (viewport.isEmpty || tabBounds.isEmpty || displayBounds.isEmpty) return false
    if (snapshot.sessionListNavigationTarget?.bounds != tabBounds) return false
    if (viewport.left < displayBounds.left || viewport.top < displayBounds.top ||
        viewport.right > displayBounds.right || viewport.bottom > displayBounds.bottom ||
        tabBounds.left < displayBounds.left || tabBounds.top < displayBounds.top ||
        tabBounds.right > displayBounds.right || tabBounds.bottom > displayBounds.bottom
    ) return false
    val tabCenterX = (tabBounds.left + tabBounds.right) / 2
    if (tabCenterX !in viewport.left..viewport.right || viewport.top >= tabBounds.bottom) return false
    val verticalGap = tabBounds.top - viewport.bottom
    // The list viewport should end at or just above the bottom navigation region. A small
    // overlap accommodates OEM layouts where accessibility bounds include separator pixels.
    return verticalGap in (-displayBounds.height * 8 / 100)..(displayBounds.height * 12 / 100)
}

/**
 * A NON_CHAT -> CHAT_LIST transition needs a structural delta located in the newly exposed
 * inbox viewport. It must also be consistent with the exact Message-tab tap and stable tab
 * anchor; a distant unrelated layout change is not accepted as navigation evidence.
 */
internal fun hasRelevantMessageStructureDelta(
    before: ChatPageSnapshot,
    after: ChatPageSnapshot,
    tabBounds: ScreenRect,
    displayBounds: ScreenRect
): Boolean {
    if (before.pageKind == after.pageKind || after.pageKind != ChatPageKind.CHAT_LIST) return false
    val viewport = after.chatListViewport ?: return false
    val changedPaths = before.changedNavigationNodePaths(after).toSet()
    val changedNodes = after.structureEvidence.filter { it.path in changedPaths && it.boundsValid }
    val hasChangedNodeInInbox = changedNodes.any { node ->
        node.right > viewport.left && node.left < viewport.right &&
            node.bottom > viewport.top && node.top < viewport.bottom
    }
    val hasExplicitListTargetInInbox =
        (after.messageListTarget != null && after.messageListCount > 0) ||
            after.chatListCandidates.isNotEmpty()
    val sameNavigationAnchor = before.messageTabAnchorPositionKey() == after.messageTabAnchorPositionKey()
    val viewportProof = isMessageViewportPositionedAgainstTab(after, tabBounds, displayBounds)
    // The completed tap was compiled from this exact tabBounds by GesturePolicyPipeline;
    // business code intentionally does not receive or inspect the final sampled touch point.
    return sameNavigationAnchor && viewportProof &&
        (hasChangedNodeInInbox || hasExplicitListTargetInInbox)
}

internal fun pageIdentityChanged(previous: ChatPageSnapshot, current: ChatPageSnapshot): Boolean =
    previous.packageName != current.packageName ||
        previous.activityClass != current.activityClass ||
        previous.windowIdentityKey() != current.windowIdentityKey() ||
        previous.pageKind != current.pageKind

/** The same live window and conversation proof is used by both chat businesses.
 * Surface keys deliberately have their old, weaker locator-only meaning; they never grant admission. */
private fun sameChatWindowGeneration(left: WindowRef, right: WindowRef): Boolean =
    left.packageName == right.packageName && left.windowId == right.windowId &&
        left.generation == right.generation

private fun chatLocatorWindow(snapshot: ChatPageSnapshot): WindowRef? {
    val messageWindow = snapshot.messageListTarget?.window ?: return null
    val inputWindow = snapshot.inputFieldTarget?.window ?: return null
    return messageWindow.takeIf { sameChatWindowGeneration(it, inputWindow) }
}

internal data class ChatWindowEvidence(val window: WindowRef, val chatTitleKey: String) {
    val windowSessionKey: String
        get() = "${window.packageName}|${window.windowId}|${window.generation}|conversation=$chatTitleKey"

    fun matches(other: ChatWindowEvidence): Boolean =
        sameChatWindowGeneration(window, other.window) && chatTitleKey == other.chatTitleKey
}

/** This is observation evidence, not identity admission, a lease or write authorization. */
internal fun collectChatWindowEvidence(snapshot: ChatPageSnapshot): ChatWindowEvidence? {
    val window = chatLocatorWindow(snapshot)?.takeIf { it.windowId >= 0 } ?: return null
    val title = snapshot.conversationIdentityKey() ?: return null
    return ChatWindowEvidence(window, title)
}

internal fun hasSameWindowSession(first: ChatPageSnapshot, second: ChatPageSnapshot): Boolean {
    val firstEvidence = collectChatWindowEvidence(first) ?: return false
    val secondEvidence = collectChatWindowEvidence(second) ?: return false
    return firstEvidence.matches(secondEvidence)
}

internal fun windowSessionKey(snapshot: ChatPageSnapshot): String? =
    collectChatWindowEvidence(snapshot)?.windowSessionKey

/** Ordinary history search needs the canonical message area and same session title, but not
 * the composer locator. This is observation evidence only and never satisfies send binding. */
internal fun searchChatWindowEvidence(snapshot: ChatPageSnapshot): ChatWindowEvidence? {
    val window = snapshot.messageListTarget?.window?.takeIf { it.windowId >= 0 && it.generation >= 0L } ?: return null
    if (snapshot.packageName.isBlank() || window.packageName != snapshot.packageName ||
        snapshot.windowIdentityKey() != "${window.packageName}|windowId=${window.windowId}|generation=${window.generation}" ||
        snapshot.inputFieldTarget?.window?.let { !sameChatWindowGeneration(window, it) } == true
    ) return null
    val title = snapshot.conversationIdentityKey() ?: return null
    return ChatWindowEvidence(window, title)
}

internal fun searchChatWindowSessionKey(snapshot: ChatPageSnapshot): String? =
    searchChatWindowEvidence(snapshot)?.windowSessionKey

internal fun isChatDetailForPackage(snapshot: ChatPageSnapshot, expectedPackage: String): Boolean =
    snapshot.packageName == expectedPackage && snapshot.pageKind == ChatPageKind.CHAT_DETAIL_CANDIDATE

/** Shared strict window gate. A selected private visit may still perform its existing
 * preparation before this proof exists; that is not a bound chat or OCR admission. */
internal fun verifyChatWindowEvidence(
    snapshot: ChatPageSnapshot, expectedPackage: String,
    evidence: ChatWindowEvidence? = collectChatWindowEvidence(snapshot)
): ChatWindowEvidence? = if (isChatDetailForPackage(snapshot, expectedPackage)) evidence else null

internal fun chatHeaderMatchMode(snapshot: ChatPageSnapshot, expectedDisplayName: String?): ChatHeaderMatchMode? =
    ChatSessionManagementPolicy.matchChatHeader(expectedDisplayName, snapshot.chatTitleText)

internal fun verifiedPlatformContactId(identity: ContactRowIdentity?): String? =
    identity?.takeIf { it.confidence == ContactIdentityConfidence.PLATFORM_ID_VERIFIED }
        ?.contactId?.takeIf(String::isNotBlank)

/** Matches a generic navigation result to the current page without using business state. */
internal fun selfNavigationMatchesInspection(
    transition: SelfNavigationTransition,
    inspection: ChatPageSnapshot
): Boolean {
    if (transition.targetActivityClass != inspection.activityClass) return false
    if (transition.targetPageGeneration == inspection.windowGeneration) return true
    val observedWindowIds = listOfNotNull(
        inspection.messageListTarget?.window?.windowId,
        inspection.inputFieldTarget?.window?.windowId,
        inspection.sessionListNavigationTarget?.nodeTarget?.window?.windowId
    ).toSet()
    return transition.targetWindowId >= 0 && transition.targetWindowId in observedWindowIds
}

/** Stable chat-surface binding key; deliberately excludes the display name/title. */
internal fun chatSurfaceKey(snapshot: ChatPageSnapshot): String? {
    val messageTarget = snapshot.messageListTarget ?: return null
    val inputTarget = snapshot.inputFieldTarget ?: return null
    val window = chatLocatorWindow(snapshot) ?: return null
    return listOf(
        window.packageName,
        window.windowId,
        window.generation,
        messageTarget.path.childIndices.joinToString("."),
        inputTarget.path.childIndices.joinToString(".")
    ).joinToString("|")
}
