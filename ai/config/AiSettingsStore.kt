package com.freedom.ai.config

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import com.freedom.ai.api.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal const val CONSENT_VERSION = 1

internal class StoredSettings(
    val model: ModelSettings = ModelSettings(),
    val key: String = "",
    val personalization: Personalization = Personalization(),
    val consentVersion: Int = 0,
    val consentAt: Long = 0L,
    val revision: Long = 0L
) {
    val granted get() = consentVersion == CONSENT_VERSION && consentAt > 0

    fun publicSettings() = AiSettings(model, key.isNotEmpty(), personalization, granted)
}

internal interface AiSettingsRepository {
    fun load(): StoredSettings

    fun update(transform: (StoredSettings) -> StoredSettings): StoredSettings
}

/** One encrypted, atomic store; missing or invalid keys never replace existing ciphertext. */
internal class AiSettingsStore(
    context: Context
) : AiSettingsRepository {
    private val file = AtomicFile(File(context.noBackupFilesDir, "ai-settings.v1"))
    private val alias = "freedom.ai.settings.v1"
    private val aad = "com.freedom.ai/settings/v1".toByteArray(Charsets.UTF_8)

    private fun key(create: Boolean): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val present = ks.getKey(alias, null)
        if (present != null) return present as SecretKey
        check(create) { "MISSING_KEY" }
        return KeyGenerator
            .getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            .apply {
                init(
                    KeyGenParameterSpec
                        .Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                        .setKeySize(256)
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setRandomizedEncryptionRequired(true)
                        .build()
                )
            }.generateKey()
    }

    override fun load(): StoredSettings {
        if (!file.baseFile.exists() && !File(file.baseFile.path + ".bak").exists()) return StoredSettings()
        val bytes = file.openRead().use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(4096)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                check(out.size() + n <= 65536) { "CONFIG_TOO_LARGE" }
                out.write(buffer, 0, n)
            }
            out.toByteArray()
        }
        check(bytes.size >= 29 && bytes[0] == 1.toByte()) { "INVALID_CIPHERTEXT" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(false), GCMParameterSpec(128, bytes.copyOfRange(1, 13)))
        cipher.updateAAD(aad)
        val raw = cipher.doFinal(bytes.copyOfRange(13, bytes.size))
        try {
            val j = JSONObject(String(raw, Charsets.UTF_8))
            check(j.getInt("format") in 1..2)
            val model = ModelSettings(
                AiProvider.valueOf(j.getString("provider")), j.getString("address"),
                j.getString("model"), j.getInt("timeout")
            ).normalized()
            val secret = j.getString("key")
            require(secret.length <= 8192 && secret.none { Character.isISOControl(it) })
            val ids = j.getJSONArray("styles")
            return StoredSettings(
                model, secret,
                Personalization(
                    List(ids.length()) { ids.getString(it) },
                    j.getString("custom")
                ),
                j.getInt("consentVersion"), j.getLong("consentAt"), j.getLong("revision")
            )
        } finally {
            raw.fill(0)
        }
    }

    override fun update(transform: (StoredSettings) -> StoredSettings): StoredSettings {
        // The sole owner transforms one authenticated snapshot before atomic replacement.
        val value = transform(load())
        val m = value.model
        val raw = JSONObject()
            .put("format", 2)
            .put("provider", m.provider.name)
            .put("address", m.address)
            .put("model", m.model)
            .put("timeout", m.timeoutMillis)
            .put("key", value.key)
            .put("styles", JSONArray(value.personalization.ids))
            .put("custom", value.personalization.custom)
            .put("consentVersion", value.consentVersion)
            .put("consentAt", value.consentAt)
            .put("revision", value.revision)
            .toString()
            .toByteArray(Charsets.UTF_8)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val existing = file.baseFile.exists() || File(file.baseFile.path + ".bak").exists()
        cipher.init(Cipher.ENCRYPT_MODE, key(!existing))
        check(cipher.iv.size == 12)
        cipher.updateAAD(aad)
        val encoded = try {
            byteArrayOf(1) + cipher.iv + cipher.doFinal(raw)
        } finally {
            raw.fill(0)
        }
        check(encoded.size <= 65536)
        val output = file.startWrite()
        try {
            output.write(encoded);
            output.fd.sync();
            file.finishWrite(output)
        } catch (
            failure: Exception
        ) {
            file.failWrite(output);
            throw failure
        }
        val actual = load()
        check(
            actual.revision == value.revision &&
                actual.model.same(value.model) &&
                actual.key == value.key &&
                actual.personalization.ids == value.personalization.ids &&
                actual.personalization.custom == value.personalization.custom &&
                actual.consentVersion == value.consentVersion &&
                actual.consentAt == value.consentAt
        ) { "CONFIG_VERIFY_FAILED" }
        return actual
    }
}
