package com.freedom.features.aireply.receivedgreetings

import com.freedom.features.aireply.shared.reply.ReplySourceEvidence

/** Ephemeral evidence from the existing verified greeting row/contact binding. Never a UI permit. */
data class GreetingReplySource(val rowKeyHash: String, val platformContactId: String)

fun GreetingReplySource.toReplySourceEvidence(): ReplySourceEvidence? {
    if (rowKeyHash.isBlank() || platformContactId.isBlank()) return null
    return ReplySourceEvidence(
        ReplySourceEvidence.greetingHash(rowKeyHash, platformContactId)
    )
}
