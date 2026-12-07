package com.freedom.features.aireply.receivedgreetings

import com.freedom.features.aireply.ports.ChatPageSnapshot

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
