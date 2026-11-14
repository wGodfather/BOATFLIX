package com.nuvio.app.features.trakt

import android.content.Context
import android.content.SharedPreferences
import com.nuvio.app.core.storage.ProfileScopedKey

internal actual object TraktAuthStorage {
    private const val preferencesName = "nuvio_trakt_auth"
    private const val payloadKey = "trakt_auth_payload"

    private var preferences: SharedPreferences? = null

    fun initialize(context: Context) {
        preferences = context.getSharedPreferences(preferencesName, Context.MODE_PRIVATE)
    }

    actual fun loadPayload(profileId: Int): String? {
        val prefs = preferences ?: return null
        val key = ProfileScopedKey.of(payloadKey, profileId)
        val stored = TraktAuthPayloadCodec.decode(prefs.getString(key, null), AndroidTraktTokenCipher)
        stored.replacement?.let { prefs.edit().putString(key, it).apply() }
        return stored.payload
    }

    actual fun savePayload(profileId: Int, payload: String) {
        preferences
            ?.edit()
            ?.putString(
                ProfileScopedKey.of(payloadKey, profileId),
                TraktAuthPayloadCodec.encode(payload, AndroidTraktTokenCipher),
            )
            ?.apply()
    }

    actual fun removeProfile(profileId: Int) {
        preferences
            ?.edit()
            ?.remove(ProfileScopedKey.of(payloadKey, profileId))
            ?.apply()
    }
}
