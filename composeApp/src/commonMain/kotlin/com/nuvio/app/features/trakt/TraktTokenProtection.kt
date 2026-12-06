package com.nuvio.app.features.trakt

import com.nuvio.app.core.storage.SecretCipher
import com.nuvio.app.core.storage.SecretValueCodec

/**
 * Platform protection for the stored Trakt auth payload (Windows DPAPI, Android Keystore).
 * Implementations may throw; the codec treats any failure as "cannot protect" or "cannot read".
 */
internal typealias TraktTokenCipher = SecretCipher

/** [payload] is the auth JSON to use; a non-null [replacement] should overwrite the stored value. */
internal data class TraktStoredPayload(
    val payload: String?,
    val replacement: String? = null,
)

/** Stored format: `enc:v1:<scheme>:<base64>`. Anything without the prefix is a legacy plain payload. */
internal object TraktAuthPayloadCodec {
    const val ENCRYPTED_PREFIX = SecretValueCodec.ENCRYPTED_PREFIX

    private val codec = SecretValueCodec(logTag = "TraktAuthStorage", label = "Trakt token")

    /** Encrypts when possible; otherwise keeps the previous plain storage so the user stays signed in. */
    fun encode(payload: String, cipher: TraktTokenCipher?): String =
        codec.encode(payload, cipher)

    fun decode(stored: String?, cipher: TraktTokenCipher?): TraktStoredPayload {
        if (stored.isNullOrBlank()) return TraktStoredPayload(payload = null)
        // A plain value from an older version is kept in use and replaced by an encrypted copy.
        // Unreadable values (copied profile, keystore reset) read as signed out and are left untouched.
        val decoded = codec.decode(stored, cipher)
        return TraktStoredPayload(payload = decoded.value, replacement = decoded.replacement)
    }
}
