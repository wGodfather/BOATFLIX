package com.nuvio.app.core.storage

import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Android: AES-GCM with a non-exportable key held in the Android Keystore. Stored as IV + ciphertext.
 * [keyAlias] names the Keystore key; changing it makes every value stored under it unreadable.
 */
internal class AndroidKeystoreSecretCipher(private val keyAlias: String) : SecretCipher {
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
        val key = checkNotNull(existingKey()) { "Keystore key missing" }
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

    private companion object {
        const val keystoreProvider = "AndroidKeyStore"
        const val transformation = "AES/GCM/NoPadding"
        const val ivLength = 12
        const val tagBits = 128
    }
}

/** Keystore key shared by the stored API keys (TMDB, MDBList, debrid providers). Trakt keeps its own key. */
internal val androidCredentialCipher: SecretCipher = AndroidKeystoreSecretCipher("com.nuvio.app.credentials.v1")

/** Protected view of the secret keys of these preferences; all other keys stay as they are. */
internal fun SharedPreferences.protectedSecrets(label: String): ProtectedSecretStore =
    ProtectedSecretStore(SharedPreferencesSecretSlots(this), androidCredentialCipher, label)

private class SharedPreferencesSecretSlots(private val preferences: SharedPreferences) : SecretSlots {
    override fun read(key: String): String? = preferences.getString(key, null)

    override fun write(key: String, value: String) {
        preferences.edit().putString(key, value).apply()
    }

    override fun remove(key: String) {
        preferences.edit().remove(key).apply()
    }
}
