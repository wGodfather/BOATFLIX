package com.nuvio.app.features.watchprogress

import platform.Foundation.NSUserDefaults

actual object WatchProgressStorage {
    private const val payloadKey = "watch_progress_payload"

    actual fun loadPayload(profileId: Int): String? =
        NSUserDefaults.standardUserDefaults.stringForKey("${payloadKey}_$profileId")

    actual fun savePayload(profileId: Int, payload: String) {
        NSUserDefaults.standardUserDefaults.setObject(payload, forKey = "${payloadKey}_$profileId")
    }

    actual fun keepDamagedPayload(profileId: Int, payload: String) {
        val key = "${payloadKey}_damaged_$profileId"
        if (NSUserDefaults.standardUserDefaults.stringForKey(key) != null) return
        NSUserDefaults.standardUserDefaults.setObject(payload, forKey = key)
    }
}
