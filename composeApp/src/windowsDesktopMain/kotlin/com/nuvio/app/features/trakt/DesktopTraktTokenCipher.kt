package com.nuvio.app.features.trakt

import com.sun.jna.platform.win32.Crypt32Util
import com.sun.jna.platform.win32.WinCrypt

/** Windows desktop: Trakt tokens are protected with the current Windows user's DPAPI key. */
internal fun desktopTraktTokenCipher(): TraktTokenCipher? =
    if (System.getProperty("os.name").orEmpty().startsWith("Windows", ignoreCase = true)) {
        WindowsDpapiTraktTokenCipher
    } else {
        null
    }

private object WindowsDpapiTraktTokenCipher : TraktTokenCipher {
    // Binds blobs to this purpose so other DPAPI blobs of the same user cannot be swapped in.
    private val entropy = "BOATFLIX.trakt.auth".encodeToByteArray()

    override val scheme: String = "dpapi"

    override fun encrypt(plain: ByteArray): ByteArray =
        Crypt32Util.cryptProtectData(plain, entropy, WinCrypt.CRYPTPROTECT_UI_FORBIDDEN, "BOATFLIX Trakt", null)

    override fun decrypt(encrypted: ByteArray): ByteArray =
        Crypt32Util.cryptUnprotectData(encrypted, entropy, WinCrypt.CRYPTPROTECT_UI_FORBIDDEN, null)
}
