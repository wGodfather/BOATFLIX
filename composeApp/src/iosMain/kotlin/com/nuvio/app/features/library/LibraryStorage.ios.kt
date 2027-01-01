package com.nuvio.app.features.library

import platform.Foundation.NSUserDefaults

actual object LibraryStorage {
    private fun payloadKey(profileId: Int) = "library_payload_$profileId"

    actual fun loadPayload(profileId: Int): String? =
        NSUserDefaults.standardUserDefaults.stringForKey(payloadKey(profileId))

    actual fun savePayload(profileId: Int, payload: String) {
        NSUserDefaults.standardUserDefaults.setObject(payload, forKey = payloadKey(profileId))
    }

    actual fun keepDamagedPayload(profileId: Int, payload: String) {
        val key = "library_payload_damaged_$profileId"
        if (NSUserDefaults.standardUserDefaults.stringForKey(key) != null) return
        NSUserDefaults.standardUserDefaults.setObject(payload, forKey = key)
    }
}
