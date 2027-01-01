package com.nuvio.app.features.downloads

import com.nuvio.app.core.storage.ProfileScopedKey
import platform.Foundation.NSUserDefaults

internal actual object DownloadsStorage {
    private const val payloadKey = "downloads_payload"
    private const val settingsKey = "downloads_settings"

    actual fun loadPayload(profileId: Int): String? =
        NSUserDefaults.standardUserDefaults.stringForKey(ProfileScopedKey.of(payloadKey, profileId))

    actual fun savePayload(profileId: Int, payload: String) {
        NSUserDefaults.standardUserDefaults.setObject(payload, forKey = ProfileScopedKey.of(payloadKey, profileId))
    }

    actual fun backupUnreadablePayload(profileId: Int, payload: String) {
        val backupKey = ProfileScopedKey.of(payloadKey, profileId) + UnreadableDownloadsPayloadSuffix
        val defaults = NSUserDefaults.standardUserDefaults
        if (defaults.objectForKey(backupKey) == null) defaults.setObject(payload, forKey = backupKey)
    }

    actual fun loadSettingsPayload(): String? =
        NSUserDefaults.standardUserDefaults.stringForKey(settingsKey)

    actual fun saveSettingsPayload(payload: String) {
        NSUserDefaults.standardUserDefaults.setObject(payload, forKey = settingsKey)
    }
}
