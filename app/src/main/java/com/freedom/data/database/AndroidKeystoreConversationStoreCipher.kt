package com.freedom.data.database

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.freedom.features.aireply.ai.ReplyLedgerStorageException
import java.io.File
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** AES-256-GCM storage encryption backed by a non-exportable Android Keystore key. */
internal class AndroidKeystoreConversationStoreCipher(
    private val keyAlias: String = KEY_ALIAS,
    associatedData: String = ASSOCIATED_DATA
) : ConversationStoreCipher {
    private val authenticatedContext = associatedData.toByteArray(Charsets.UTF_8)
    override fun encrypt(plaintext: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getKey(createIfMissing = true))
        cipher.updateAAD(authenticatedContext)
        val encrypted = cipher.doFinal(plaintext)
        return cipher.iv + encrypted
    }

    override fun decrypt(ciphertext: ByteArray): ByteArray {
        require(ciphertext.size >= GCM_IV_LENGTH + GCM_TAG_LENGTH_BYTES) { "会话存储密文长度无效" }
        val iv = ciphertext.copyOfRange(0, GCM_IV_LENGTH)
        val encrypted = ciphertext.copyOfRange(GCM_IV_LENGTH, ciphertext.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getKey(createIfMissing = false), GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
        cipher.updateAAD(authenticatedContext)
        return cipher.doFinal(encrypted)
    }

    private fun getKey(createIfMissing: Boolean): SecretKey = synchronized(KEY_CREATION_LOCK) {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(keyAlias, null) as? SecretKey)?.let { return@synchronized it }
        // A missing key for existing ciphertext is a storage failure, not an empty
        // store. Never create a replacement key during decryption.
        check(createIfMissing && !keyStore.containsAlias(keyAlias)) { "STORE_KEY_UNAVAILABLE" }

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                keyAlias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        generator.generateKey()
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "freedom_conversation_store_aes_gcm_v2"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val GCM_IV_LENGTH = 12
        const val GCM_TAG_LENGTH_BITS = 128
        const val GCM_TAG_LENGTH_BYTES = GCM_TAG_LENGTH_BITS / 8
        const val ASSOCIATED_DATA = "FREEDOM_CONVERSATION_STORE_V2"
        val KEY_CREATION_LOCK = Any()
    }
}

/** Stateless envelope helpers shared by the existing reply ledgers. The caller retains
 * its repository lock, record validation, state transitions and all storage ownership. */
internal fun <T> readReplyLedgerSnapshot(
    file: File,
    header: String,
    cipher: ConversationStoreCipher,
    parse: (List<String>) -> T
): T {
    val bytes = ledgerOperation("READ") {
        val path = file.toPath()
        if (Files.notExists(path)) null else {
            check(Files.isRegularFile(path)) { "LEDGER_NOT_REGULAR_FILE" }
            Files.readAllBytes(path)
        }
    } ?: return parse(emptyList())
    val text = ledgerOperation("FORMAT") { bytes.decodeToString(throwOnInvalidSequence = true) }
    val encrypted = text.substringBefore('\n').removeSuffix("\r") == header
    val plaintext = if (encrypted) {
        val payload = ledgerOperation("FORMAT") {
            val lines = text.lineSequence().toList()
            check(lines.size == 2 && lines[1].isNotBlank()) { "LEDGER_ENVELOPE_INVALID" }
            Base64.getUrlDecoder().decode(lines[1])
        }
        ledgerOperation("AUTHENTICATION") { cipher.decrypt(payload) }
    } else {
        // Old production ledgers only wrote nonempty record collections. A zero-byte
        // or unknown-version file cannot safely be treated as an empty send journal.
        ledgerOperation("FORMAT") {
            check(text.isNotBlank() && !text.startsWith("#")) { "LEDGER_LEGACY_FORMAT_INVALID" }
        }
        bytes
    }
    val records = ledgerOperation("RECORD") {
        val decoded = plaintext.decodeToString(throwOnInvalidSequence = true)
        parse(decoded.reader().buffered().use { it.readLines() })
    }
    // Only fully validated old snapshots are migrated. Preserve the original row
    // bytes (including historical fields) rather than reserializing during migration.
    if (!encrypted) writeReplyLedgerSnapshot(file, header, cipher, plaintext)
    return records
}

internal fun writeReplyLedgerSnapshot(
    file: File,
    header: String,
    cipher: ConversationStoreCipher,
    plaintext: ByteArray
) {
    val encrypted = ledgerOperation("ENCRYPT") { cipher.encrypt(plaintext) }
    val envelope = header + "\n" + Base64.getUrlEncoder().withoutPadding().encodeToString(encrypted)
    ledgerOperation("WRITE") {
        val target = file.absoluteFile.toPath()
        val parent = target.parent
        Files.createDirectories(parent)
        // The temporary file contains ciphertext only. Sync before atomic publish;
        // never fall back to destructive non-atomic replacement.
        val temporary = Files.createTempFile(parent, file.name + ".", ".tmp")
        try {
            Files.write(temporary, envelope.toByteArray(Charsets.UTF_8))
            FileChannel.open(temporary, StandardOpenOption.WRITE).use { it.force(true) }
            Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } finally {
            Files.deleteIfExists(temporary)
        }
    }
}

internal inline fun <T> ledgerOperation(stage: String, block: () -> T): T = try {
    block()
} catch (failure: ReplyLedgerStorageException) {
    throw failure
} catch (failure: Exception) {
    // No record, chat identifier, plaintext or raw platform exception is exposed.
    throw ReplyLedgerStorageException("REPLY_LEDGER_${stage}_FAILED:" + failure.javaClass.simpleName)
}
