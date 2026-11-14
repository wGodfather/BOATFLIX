package com.nuvio.app.features.trakt

/** No DPAPI outside Windows: Trakt tokens keep the previous plain storage. */
internal fun desktopTraktTokenCipher(): TraktTokenCipher? = null
