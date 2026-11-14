package com.nuvio.app.features.trakt

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Android: AES-GCM with a non-exportable key held in the Android Keystore. Stored as IV + ciphertext. */
internal object AndroidTraktTokenCipher : TraktTokenCipher {
    private const val keystoreProvider = "AndroidKeyStore"
    private const val keyAlias = "com.nuvio.app.trakt.auth.v1"
    private const val transformation = "AES/GCM/NoPadding"
    private const val ivLength = 12
    private const val tagBits = 128

    override val scheme: String = "aesgcm"

    override fun encrypt(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(transformation)
        cipher.init(Cipher.ENCRYPT_MODE, synchronized(this) { existingKey() ?: createKey() })
        val iv = cipher.iv
        check(iv.size == ivLength) { "Unexpected IV length" }
        return iv + cipher.doFinal(plain)
    }

    override fun decrypt(encrypted: ByteArray): ByteArray {
        require(encrypted.size > ivLength) { "Encrypted value too short" }
        // Never create a key here: a missing key means the value can no longer be read.
        val key = checkNotNull(existingKey()) { "Trakt token key missing" }
        val cipher = Cipher.getInstance(transformation)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(tagBits, encrypted, 0, ivLength))
        return cipher.doFinal(encrypted, ivLength, encrypted.size - ivLength)
    }

    private fun existingKey(): SecretKey? =
        KeyStore.getInstance(keystoreProvider).apply { load(null) }.getKey(keyAlias, null) as? SecretKey

    private fun createKey(): SecretKey =
        KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, keystoreProvider).run {
            init(
                KeyGenParameterSpec.Builder(keyAlias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
            )
            generateKey()
        }
}
