package com.nuvio.app.features.trakt

import com.nuvio.app.core.storage.desktopSecretCipher

/**
 * Windows desktop: Trakt tokens are protected with the current Windows user's DPAPI key.
 * The purpose tag must stay as it is, or tokens stored by earlier versions become unreadable.
 */
internal fun desktopTraktTokenCipher(): TraktTokenCipher? =
    desktopSecretCipher(purpose = "BOATFLIX.trakt.auth", description = "BOATFLIX Trakt")
