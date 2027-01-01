package com.nuvio.app.features.watched

import com.nuvio.app.core.storage.DesktopStorage

actual object WatchedStorage {
    private val store = DesktopStorage.store("nuvio_watched")

    actual fun loadPayload(profileId: Int): String? =
        store.getString("watched_$profileId")

    actual fun savePayload(profileId: Int, payload: String) {
        store.putStringOrThrow("watched_$profileId", payload)
    }

    actual fun keepDamagedPayload(profileId: Int, payload: String) {
        val key = "watched_damaged_$profileId"
        if (!store.contains(key)) store.putString(key, payload)
    }
}
