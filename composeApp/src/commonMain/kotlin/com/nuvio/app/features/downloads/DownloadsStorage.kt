package com.nuvio.app.features.downloads

internal expect object DownloadsStorage {
    fun loadPayload(): String?
    fun savePayload(payload: String)

    /**
     * Keeps a copy of the active profile's payload that could not be parsed, before any save can
     * overwrite it. An existing copy is never overwritten. While one exists the startup sweep
     * deletes nothing.
     */
    fun backupUnreadablePayload(payload: String)

    /** The download preferences of this device (see [DownloadsSettings]); shared by every profile. */
    fun loadSettingsPayload(): String?
    fun saveSettingsPayload(payload: String)
}

/** Suffix of the key that keeps a downloads payload which could not be parsed. */
internal const val UnreadableDownloadsPayloadSuffix = ".unreadable"
