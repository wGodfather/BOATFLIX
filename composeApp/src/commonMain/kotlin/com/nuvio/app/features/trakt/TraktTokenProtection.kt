package com.nuvio.app.features.trakt

import co.touchlab.kermit.Logger
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/**
 * Platform protection for the stored Trakt auth payload (Windows DPAPI, Android Keystore).
 * Implementations may throw; the codec treats any failure as "cannot protect" or "cannot read".
 */
internal interface TraktTokenCipher {
    /** Short tag written into stored values, so a value is only opened by the scheme that wrote it. */
    val scheme: String
    fun encrypt(plain: ByteArray): ByteArray
    fun decrypt(encrypted: ByteArray): ByteArray
}

/** [payload] is the auth JSON to use; a non-null [replacement] should overwrite the stored value. */
internal data class TraktStoredPayload(
    val payload: String?,
    val replacement: String? = null,
)

/** Stored format: `enc:v1:<scheme>:<base64>`. Anything without the prefix is a legacy plain payload. */
@OptIn(ExperimentalEncodingApi::class)
internal object TraktAuthPayloadCodec {
    const val ENCRYPTED_PREFIX = "enc:v1:"

    private val log = Logger.withTag("TraktAuthStorage")

    /** Encrypts when possible; otherwise keeps the previous plain storage so the user stays signed in. */
    fun encode(payload: String, cipher: TraktTokenCipher?): String =
        encryptOrNull(payload, cipher) ?: payload

    fun decode(stored: String?, cipher: TraktTokenCipher?): TraktStoredPayload {
        if (stored.isNullOrBlank()) return TraktStoredPayload(payload = null)
        if (!stored.startsWith(ENCRYPTED_PREFIX)) {
            // Plain value from an older version: keep using it and replace it with an encrypted copy.
            return TraktStoredPayload(payload = stored, replacement = encryptOrNull(stored, cipher))
        }
        // Unreadable values (copied profile, keystore reset) read as signed out and are left untouched.
        return TraktStoredPayload(payload = decryptOrNull(stored, cipher))
    }

    private fun encryptOrNull(payload: String, cipher: TraktTokenCipher?): String? {
        if (cipher == null) return null
        val encoded = try {
            ENCRYPTED_PREFIX + cipher.scheme + ":" + Base64.encode(cipher.encrypt(payload.encodeToByteArray()))
        } catch (error: Throwable) {
            log.w { "Trakt token encryption unavailable (${error::class.simpleName}); keeping plain storage" }
            return null
        }
        // Never store a value that cannot be read back.
        if (decryptOrNull(encoded, cipher) != payload) {
            log.w { "Trakt token encryption did not round-trip; keeping plain storage" }
            return null
        }
        return encoded
    }

    private fun decryptOrNull(stored: String, cipher: TraktTokenCipher?): String? {
        if (cipher == null) {
            log.w { "Encrypted Trakt token found but no cipher is available on this platform" }
            return null
        }
        val body = stored.removePrefix(ENCRYPTED_PREFIX)
        val scheme = body.substringBefore(':', missingDelimiterValue = "")
        if (scheme != cipher.scheme) {
            log.w { "Trakt token was stored with an unknown protection scheme" }
            return null
        }
        return try {
            cipher.decrypt(Base64.decode(body.substringAfter(':')))
                .decodeToString(throwOnInvalidSequence = true)
        } catch (error: Throwable) {
            log.w { "Trakt token could not be decrypted (${error::class.simpleName}); treating as signed out" }
            null
        }
    }
}
