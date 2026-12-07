package com.freedom.adapters.social.momo.shared.profile

/** Shared privacy-preserving identity normalization and stable anchor hashing. */
internal object MomoIdentityAnchorPolicy {
    fun normalizeIdentityDisplayName(value: String?): String =
        java.text.Normalizer.normalize(value.orEmpty().trim(), java.text.Normalizer.Form.NFC)
            .replace(Regex("\\s+"), " ")

    fun extractChatPeerName(value: String?): String {
        val title = normalizeIdentityDisplayName(value)
        if (!title.startsWith("与") || !title.endsWith("对话")) return ""
        return normalizeIdentityDisplayName(title.removePrefix("与").removeSuffix("对话"))
    }

    fun sha256IdentityAnchor(value: String): String =
        java.security.MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { byte -> "%02x".format(byte) }
}
