package com.nuvio.app.core.storage

import co.touchlab.kermit.Logger
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

/**
 * Platform protection for secrets stored on disk (Windows DPAPI, Android Keystore).
 * Implementations may throw; the codec treats any failure as "cannot protect" or "cannot read".
 */
internal interface SecretCipher {
    /** Short tag written into stored values, so a value is only opened by the scheme that wrote it. */
    val scheme: String
    fun encrypt(plain: ByteArray): ByteArray
    fun decrypt(encrypted: ByteArray): ByteArray
}

/** [value] is the secret to use; a non-null [replacement] should overwrite the stored value. */
internal data class StoredSecret(
    val value: String?,
    val replacement: String? = null,
)

/**
 * Stored format: `enc:v1:<scheme>:<base64>`. Anything without the prefix is a legacy plain value.
 * [label] names the kind of secret in log lines. The secret, its length or a part of it is never logged.
 */
@OptIn(ExperimentalEncodingApi::class)
internal class SecretValueCodec(
    logTag: String,
    private val label: String,
) {
    private val log = Logger.withTag(logTag)

    /** Encrypts when possible; otherwise keeps the previous plain storage so the value is not lost. */
    fun encode(value: String, cipher: SecretCipher?): String =
        encryptOrNull(value, cipher) ?: value

    fun decode(stored: String?, cipher: SecretCipher?): StoredSecret {
        if (stored == null) return StoredSecret(value = null)
        if (!stored.startsWith(ENCRYPTED_PREFIX)) {
            // Plain value from an older version: keep using it and replace it with an encrypted copy.
            return StoredSecret(value = stored, replacement = encryptOrNull(stored, cipher))
        }
        // Unreadable values (copied profile, keystore reset) read as not set and are left untouched.
        return StoredSecret(value = decryptOrNull(stored, cipher))
    }

    private fun encryptOrNull(value: String, cipher: SecretCipher?): String? {
        // A blank value (a cleared key) holds nothing to protect and stays as it is.
        if (cipher == null || value.isBlank()) return null
        val encoded = try {
            ENCRYPTED_PREFIX + cipher.scheme + ":" + Base64.encode(cipher.encrypt(value.encodeToByteArray()))
        } catch (error: Throwable) {
            log.w { "$label encryption unavailable (${error::class.simpleName}); keeping plain storage" }
            return null
        }
        // Never store a value that cannot be read back.
        if (decryptOrNull(encoded, cipher) != value) {
            log.w { "$label encryption did not round-trip; keeping plain storage" }
            return null
        }
        return encoded
    }

    private fun decryptOrNull(stored: String, cipher: SecretCipher?): String? {
        if (cipher == null) {
            log.w { "Encrypted $label found but no cipher is available on this platform" }
            return null
        }
        val body = stored.removePrefix(ENCRYPTED_PREFIX)
        val scheme = body.substringBefore(':', missingDelimiterValue = "")
        if (scheme != cipher.scheme) {
            log.w { "$label was stored with an unknown protection scheme" }
            return null
        }
        return try {
            cipher.decrypt(Base64.decode(body.substringAfter(':')))
                .decodeToString(throwOnInvalidSequence = true)
        } catch (error: Throwable) {
            log.w { "$label could not be decrypted (${error::class.simpleName}); treating as not set" }
            null
        }
    }

    companion object {
        const val ENCRYPTED_PREFIX = "enc:v1:"
    }
}

/** The string slots a [ProtectedSecretStore] works on. Each platform adapts its own preferences store. */
internal interface SecretSlots {
    fun read(key: String): String?
    fun write(key: String, value: String)
    fun remove(key: String)
}

/**
 * Keeps secrets encrypted in the same slot that held the plain value before, so profile scoping,
 * removal and account wipe keep working on the same keys.
 *
 * Upgrade rule on [load]: a plain value left by an older version is returned as it is and is
 * overwritten by its encrypted form in a single write. The plain value is therefore only gone once
 * the encrypted one is in its place; when it cannot be encrypted or written, the plain value stays.
 * An encrypted value that cannot be read is "not set": nothing is deleted or rewritten.
 */
internal class ProtectedSecretStore(
    private val slots: SecretSlots,
    private val cipher: SecretCipher?,
    private val label: String,
) {
    private val lock = SynchronizedObject()
    private val log = Logger.withTag(LOG_TAG)
    private val codec = SecretValueCodec(LOG_TAG, label)

    fun load(key: String): String? = synchronized(lock) {
        val stored = slots.read(key)
        val decoded = codec.decode(stored, cipher)
        val replacement = decoded.replacement
        // Skip the rewrite when the slot changed meanwhile (cleared on sign-out, or saved again).
        if (replacement != null && slots.read(key) == stored) {
            try {
                slots.write(key, replacement)
            } catch (error: Throwable) {
                log.w { "$label could not be rewritten encrypted (${error::class.simpleName}); keeping plain storage" }
            }
        }
        decoded.value
    }

    /** A null [value] removes the slot. */
    fun save(key: String, value: String?) {
        synchronized(lock) {
            if (value == null) {
                slots.remove(key)
            } else {
                slots.write(key, codec.encode(value, cipher))
            }
        }
    }

    private companion object {
        const val LOG_TAG = "SecretStorage"
    }
}
