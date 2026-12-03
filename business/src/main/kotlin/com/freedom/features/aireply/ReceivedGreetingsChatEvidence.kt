package com.freedom.features.aireply

import com.freedom.features.aireply.ports.ChatPageSnapshot

/** Greeting admission keeps its existing evidence boundary; the shared page owner
 * implements the header, locator, generation and conversation comparisons. */
internal fun matchesReceivedGreetingsChatHeader(
    snapshot: ChatPageSnapshot, displayName: String?
): Boolean = chatHeaderMatchMode(snapshot, displayName) != null

internal fun collectReceivedGreetingsChatWindowEvidence(
    snapshot: ChatPageSnapshot
): ChatWindowEvidence? = collectChatWindowEvidence(snapshot)

internal fun verifyReceivedGreetingsChatWindowEvidence(
    snapshot: ChatPageSnapshot, expectedPackage: String, evidence: ChatWindowEvidence?
): ChatWindowEvidence? = verifyChatWindowEvidence(snapshot, expectedPackage, evidence)

/**
 * A transition can expose chat anchors before its composer/list enters the display.
 * This is binding readiness, not a page fingerprint or a gesture target calculation.
 * Only explicit offscreen evidence defers admission; missing diagnostic evidence
 * does not replace the existing independent identity/window proof.
 */
internal fun hasOffscreenGreetingChatLocators(snapshot: ChatPageSnapshot): Boolean {
    val display = snapshot.screenBounds?.takeUnless { it.isEmpty } ?: return false
    val paths = listOfNotNull(snapshot.messageListTarget, snapshot.inputFieldTarget)
        .map { it.path.childIndices.joinToString("/") }
    return snapshot.structureEvidence.any { node ->
        node.path in paths && node.boundsValid &&
            (node.right <= display.left || node.left >= display.right ||
                node.bottom <= display.top || node.top >= display.bottom)
    }
}
