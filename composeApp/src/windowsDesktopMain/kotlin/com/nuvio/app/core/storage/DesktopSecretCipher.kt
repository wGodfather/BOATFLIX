package com.nuvio.app.core.storage

import com.sun.jna.platform.win32.Crypt32Util
import com.sun.jna.platform.win32.WinCrypt

/**
 * Windows desktop: secrets are protected with the current Windows user's DPAPI key.
 * [purpose] binds blobs to one use, so other DPAPI blobs of the same user cannot be swapped in;
 * changing it makes every value stored with it unreadable. [description] is only a note inside the blob.
 */
internal fun desktopSecretCipher(purpose: String, description: String): SecretCipher? =
    if (System.getProperty("os.name").orEmpty().startsWith("Windows", ignoreCase = true)) {
        WindowsDpapiSecretCipher(entropy = purpose.encodeToByteArray(), description = description)
    } else {
        null
    }

private class WindowsDpapiSecretCipher(
    private val entropy: ByteArray,
    private val description: String,
) : SecretCipher {
    override val scheme: String = "dpapi"

    override fun encrypt(plain: ByteArray): ByteArray =
        Crypt32Util.cryptProtectData(plain, entropy, WinCrypt.CRYPTPROTECT_UI_FORBIDDEN, description, null)

    override fun decrypt(encrypted: ByteArray): ByteArray =
        Crypt32Util.cryptUnprotectData(encrypted, entropy, WinCrypt.CRYPTPROTECT_UI_FORBIDDEN, null)
}
