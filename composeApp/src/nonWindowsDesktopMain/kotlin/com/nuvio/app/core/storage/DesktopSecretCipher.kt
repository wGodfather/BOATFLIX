package com.nuvio.app.core.storage

/** No DPAPI outside Windows: secrets keep the previous plain storage. */
@Suppress("UNUSED_PARAMETER")
internal fun desktopSecretCipher(purpose: String, description: String): SecretCipher? = null
