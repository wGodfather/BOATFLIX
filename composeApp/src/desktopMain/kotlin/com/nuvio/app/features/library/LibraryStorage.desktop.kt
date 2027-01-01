package com.nuvio.app.features.library

import com.nuvio.app.core.storage.DesktopStorage

internal actual object LibraryStorage {
    private val store = DesktopStorage.store("nuvio_library")

    actual fun loadPayload(profileId: Int): String? =
        store.getString("library_$profileId")

    actual fun savePayload(profileId: Int, payload: String) {
        store.putStringOrThrow("library_$profileId", payload)
    }

    actual fun keepDamagedPayload(profileId: Int, payload: String) {
        val key = "library_damaged_$profileId"
        if (!store.contains(key)) store.putString(key, payload)
    }
}
