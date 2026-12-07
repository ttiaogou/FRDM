package com.freedom.adapters.social.momo.shared.profile

/** Shared scalar evidence parser; it does not own a profile or business flow. */
internal object MomoProfileDistanceEvidence {
    internal val pattern = Regex("(?<![0-9.])([0-9]+(?:\\.[0-9]+)?)\\s*(公里|千米|km|m)(?![a-z])", RegexOption.IGNORE_CASE)

    fun parseDistanceToken(token: String): Double? {
        val match = pattern.matchEntire(token.trim()) ?: return null
        val amount = match.groupValues[1].toDoubleOrNull() ?: return null
        val km = if (match.groupValues[2].equals("m", ignoreCase = true)) amount / 1_000.0 else amount
        return km.takeIf { it.isFinite() && it >= 0.0 }
    }
}
