package com.freedom.features.aireply.shared.reply

import java.security.MessageDigest

/** Neutral persisted provenance hash; raw source identity never enters the shared reply ledger. */
data class ReplySourceEvidence(val sourceHash: String) {
    init { require(sourceHash.isNotBlank()) }

    companion object {
        fun greetingHash(rowKeyHash: String, platformContactId: String): String {
            val value = "greeting:${rowKeyHash.length}:$rowKeyHash:${platformContactId.length}:$platformContactId"
            return MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
        }
    }
}
