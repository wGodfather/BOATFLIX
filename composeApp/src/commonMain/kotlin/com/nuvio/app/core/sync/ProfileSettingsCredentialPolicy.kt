package com.nuvio.app.core.sync

import kotlinx.serialization.json.JsonObject

internal const val PROFILE_PLAYER_SETTINGS_FEATURE = "player_settings"
internal const val PROFILE_DEBRID_SETTINGS_FEATURE = "debrid_settings"
internal const val PROFILE_TMDB_SETTINGS_FEATURE = "tmdb_settings"
internal const val PROFILE_MDBLIST_SETTINGS_FEATURE = "mdblist_settings"

private val profileCredentialKeys = mapOf(
    PROFILE_PLAYER_SETTINGS_FEATURE to setOf(
        "animeskip_client_id",
        "introdb_api_key",
    ),
    PROFILE_DEBRID_SETTINGS_FEATURE to setOf(
        "debrid_torbox_api_key",
        "debrid_premiumize_api_key",
        "debrid_real_debrid_api_key",
    ),
    PROFILE_TMDB_SETTINGS_FEATURE to setOf("tmdb_api_key"),
    PROFILE_MDBLIST_SETTINGS_FEATURE to setOf("mdblist_api_key"),
)

// Debrid storage names every provider key debrid_<provider>_api_key, so a provider added later is covered
// without being listed above.
private fun isProfileCredentialKey(feature: String, key: String): Boolean =
    key in profileCredentialKeys[feature].orEmpty() ||
        (feature == PROFILE_DEBRID_SETTINGS_FEATURE && key.startsWith("debrid_") && key.endsWith("_api_key"))

internal fun withoutProfileCredentials(feature: String, payload: JsonObject): JsonObject {
    if (payload.keys.none { isProfileCredentialKey(feature, it) }) return payload
    return JsonObject(payload.filterKeys { !isProfileCredentialKey(feature, it) })
}

internal fun preservingLocalProfileCredentials(
    feature: String,
    remotePayload: JsonObject,
    localPayload: JsonObject,
): JsonObject {
    if (feature == PROFILE_TMDB_SETTINGS_FEATURE) return withoutProfileCredentials(feature, remotePayload)
    val merged = withoutProfileCredentials(feature, remotePayload).toMutableMap()
    localPayload.forEach { (key, localValue) ->
        if (isProfileCredentialKey(feature, key)) merged[key] = localValue
    }
    return JsonObject(merged)
}
