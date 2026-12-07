package com.freedom.features.aireply.shared.session

import com.freedom.core.accessibility.api.WindowRef
import com.freedom.features.aireply.ports.ChatSessionManagementPolicy
import com.freedom.features.aireply.ports.ChatHeaderMatchMode
import com.freedom.features.conversation.domain.contact.ContactRowIdentity
import com.freedom.features.conversation.domain.contact.ContactIdentityConfidence
import com.freedom.features.aireply.ports.ChatPageKind
import com.freedom.features.aireply.ports.ChatPageSnapshot

/** The same live window and conversation proof is used by both chat businesses.
 * Surface keys deliberately have their old, weaker locator-only meaning; they never grant admission. */
private fun sameChatWindowGeneration(left: WindowRef, right: WindowRef): Boolean =
    left.packageName == right.packageName && left.windowId == right.windowId &&
        left.generation == right.generation

internal fun chatLocatorWindow(snapshot: ChatPageSnapshot): WindowRef? {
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
