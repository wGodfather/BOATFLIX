package com.nuvio.app.features.watched

import platform.Foundation.NSUserDefaults

actual object WatchedStorage {
    private fun payloadKey(profileId: Int) = "watched_payload_$profileId"

    actual fun loadPayload(profileId: Int): String? =
        NSUserDefaults.standardUserDefaults.stringForKey(payloadKey(profileId))

    actual fun savePayload(profileId: Int, payload: String) {
        NSUserDefaults.standardUserDefaults.setObject(payload, forKey = payloadKey(profileId))
    }

    actual fun keepDamagedPayload(profileId: Int, payload: String) {
        val key = "watched_payload_damaged_$profileId"
        if (NSUserDefaults.standardUserDefaults.stringForKey(key) != null) return
        NSUserDefaults.standardUserDefaults.setObject(payload, forKey = key)
    }
}

