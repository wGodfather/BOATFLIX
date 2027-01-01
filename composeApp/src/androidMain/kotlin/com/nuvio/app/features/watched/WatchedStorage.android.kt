package com.nuvio.app.features.watched

import android.content.Context
import android.content.SharedPreferences

actual object WatchedStorage {
    private const val preferencesName = "nuvio_watched"
    private fun payloadKey(profileId: Int) = "watched_payload_$profileId"

    private var preferences: SharedPreferences? = null

    fun initialize(context: Context) {
        preferences = context.getSharedPreferences(preferencesName, Context.MODE_PRIVATE)
    }

    actual fun loadPayload(profileId: Int): String? =
        preferences?.getString(payloadKey(profileId), null)

    actual fun savePayload(profileId: Int, payload: String) {
        preferences
            ?.edit()
            ?.putString(payloadKey(profileId), payload)
            ?.apply()
    }

    actual fun keepDamagedPayload(profileId: Int, payload: String) {
        val key = "watched_payload_damaged_$profileId"
        preferences?.takeUnless { it.contains(key) }?.edit()?.putString(key, payload)?.apply()
    }
}

