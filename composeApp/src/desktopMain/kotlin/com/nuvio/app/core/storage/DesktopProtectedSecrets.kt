package com.nuvio.app.core.storage

/**
 * Cipher shared by the stored credentials other than Trakt, which keeps its own purpose tag
 * (Simkl and MDBList sign-in, and the TMDB, MDBList and debrid API keys). Null where the
 * platform has no protection, in which case the values keep the previous plain storage.
 */
internal val desktopCredentialCipher: SecretCipher? by lazy {
    desktopSecretCipher(purpose = "BOATFLIX.credentials", description = "BOATFLIX credentials")
}

/** Protected view of the secret keys of this store; all other keys stay as they are. */
internal fun DesktopStorage.Store.protectedSecrets(label: String): ProtectedSecretStore =
    ProtectedSecretStore(DesktopStoreSecretSlots(this), desktopCredentialCipher, label)

private class DesktopStoreSecretSlots(private val store: DesktopStorage.Store) : SecretSlots {
    override fun read(key: String): String? = store.getString(key)

    override fun write(key: String, value: String) {
        store.putString(key, value)
    }

    override fun remove(key: String) {
        store.remove(key)
    }
}
