package com.nuvio.app.features.downloads

import android.content.Context
import android.content.SharedPreferences
import com.nuvio.app.core.storage.ProfileScopedKey

internal actual object DownloadsStorage {
    private const val preferencesName = "nuvio_downloads"
    private const val payloadKey = "downloads_payload"
    private const val settingsKey = "downloads_settings"

    private var preferences: SharedPreferences? = null

    fun initialize(context: Context) {
        preferences = context.getSharedPreferences(preferencesName, Context.MODE_PRIVATE)
    }

    actual fun loadPayload(): String? =
        preferences?.getString(ProfileScopedKey.of(payloadKey), null)

    actual fun savePayload(payload: String) {
        preferences
            ?.edit()
            ?.putString(ProfileScopedKey.of(payloadKey), payload)
            ?.apply()
    }

    actual fun backupUnreadablePayload(payload: String) {
        val backupKey = ProfileScopedKey.of(payloadKey) + UnreadableDownloadsPayloadSuffix
        val current = preferences ?: return
        if (!current.contains(backupKey)) current.edit().putString(backupKey, payload).apply()
    }

    actual fun loadSettingsPayload(): String? = preferences?.getString(settingsKey, null)

    actual fun saveSettingsPayload(payload: String) {
        preferences
            ?.edit()
            ?.putString(settingsKey, payload)
            ?.apply()
    }
}
