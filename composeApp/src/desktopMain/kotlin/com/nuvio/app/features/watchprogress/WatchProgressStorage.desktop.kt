package com.nuvio.app.features.watchprogress

import com.nuvio.app.core.storage.DesktopStorage

internal actual object WatchProgressStorage {
    private val store = DesktopStorage.store("nuvio_watch_progress")

    actual fun loadPayload(profileId: Int): String? =
        store.getString("watch_progress_$profileId")

    actual fun savePayload(profileId: Int, payload: String) {
        store.putStringOrThrow("watch_progress_$profileId", payload)
    }

    actual fun keepDamagedPayload(profileId: Int, payload: String) {
        val key = "watch_progress_damaged_$profileId"
        if (!store.contains(key)) store.putString(key, payload)
    }
}
