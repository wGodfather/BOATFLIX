package com.nuvio.app.features.downloads

/**
 * The lists are kept per profile. The caller names the profile its list belongs to: a transfer saves
 * its progress at any time, also while the active profile is being switched.
 */
internal expect object DownloadsStorage {
    fun loadPayload(profileId: Int): String?
    fun savePayload(profileId: Int, payload: String)

    /**
     * Keeps a copy of a profile's payload that could not be parsed, before any save can
     * overwrite it. An existing copy is never overwritten. While one exists the startup sweep
     * deletes nothing.
     */
    fun backupUnreadablePayload(profileId: Int, payload: String)

    /** The download preferences of this device (see [DownloadsSettings]); shared by every profile. */
    fun loadSettingsPayload(): String?
    fun saveSettingsPayload(payload: String)
}

/** Suffix of the key that keeps a downloads payload which could not be parsed. */
internal const val UnreadableDownloadsPayloadSuffix = ".unreadable"
