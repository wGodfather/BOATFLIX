package com.nuvio.app.features.trakt

import com.nuvio.app.core.storage.AndroidKeystoreSecretCipher

/**
 * Android: Trakt tokens use AES-GCM with their own non-exportable Android Keystore key.
 * The alias must stay as it is, or tokens stored by earlier versions become unreadable.
 */
internal object AndroidTraktTokenCipher :
    TraktTokenCipher by AndroidKeystoreSecretCipher("com.nuvio.app.trakt.auth.v1")
