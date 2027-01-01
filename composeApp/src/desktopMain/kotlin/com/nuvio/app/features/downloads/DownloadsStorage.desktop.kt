package com.nuvio.app.features.downloads

import com.nuvio.app.core.diagnostics.DesktopDiagnosticsLog
import com.nuvio.app.core.storage.DesktopStorage
import com.nuvio.app.core.storage.ProfileScopedKey
import java.io.File
import java.util.Properties

private const val DownloadsStoreName = "nuvio_downloads"

// Not a download list: must never match storedDownloadsKey below.
private const val DownloadSettingsKey = "download_settings"

internal actual object DownloadsStorage {
    private val store = DesktopStorage.store(DownloadsStoreName)

    actual fun loadPayload(profileId: Int): String? =
        store.getString(ProfileScopedKey.of("downloads", profileId))

    actual fun savePayload(profileId: Int, payload: String) {
        store.putString(ProfileScopedKey.of("downloads", profileId), payload)
    }

    actual fun backupUnreadablePayload(profileId: Int, payload: String) {
        backupUnreadableDownloadsPayload(store, ProfileScopedKey.of("downloads", profileId), payload) { line ->
            DesktopDiagnosticsLog.append("downloads.log", line)
        }
    }

    actual fun loadSettingsPayload(): String? = store.getString(DownloadSettingsKey)

    actual fun saveSettingsPayload(payload: String) {
        store.putString(DownloadSettingsKey, payload)
    }
}

/**
 * Copies a payload that could not be parsed to "<key>.unreadable" unless such a copy exists. The
 * store persists the copy before the caller can save over [key]. Never logs the payload itself.
 * True when a copy was written now.
 */
internal fun backupUnreadableDownloadsPayload(
    store: DesktopStorage.Store,
    key: String,
    payload: String,
    log: (String) -> Unit,
): Boolean {
    val backupKey = key + UnreadableDownloadsPayloadSuffix
    if (store.contains(backupKey)) return false
    store.putString(backupKey, payload)
    log("Downloads list $key could not be read; kept it as $backupKey (${payload.length} chars). Leftover partial files are not removed while it exists.")
    return true
}

private val storedDownloadsKey = Regex("downloads(_\\d+)?")
private val unreadableDownloadsKey = Regex("downloads(_\\d+)?" + Regex.escape(UnreadableDownloadsPayloadSuffix))

/**
 * The download records of every profile (they share one downloads directory), read fresh from
 * disk rather than from the cached store, so a list another instance wrote counts too. Any list
 * that cannot be read or parsed makes the whole result [DownloadRecordsLoad.Failed].
 */
internal fun loadAllProfileDownloadRecords(
    file: File = DesktopStorage.rootDir.resolve("$DownloadsStoreName.properties").toFile(),
): Pair<DownloadRecordsLoad, List<DownloadItem>> {
    if (!file.isFile) return DownloadRecordsLoad.Missing to emptyList()
    val properties = Properties()
    try {
        file.inputStream().use { properties.load(it) }
    } catch (_: Exception) {
        return DownloadRecordsLoad.Failed to emptyList()
    }
    // A kept unreadable list may hold the records of partial files: nothing proves any file unused.
    if (properties.stringPropertyNames().any { unreadableDownloadsKey.matches(it) }) {
        return DownloadRecordsLoad.UnreadableBackup to emptyList()
    }
    val payloads = properties.stringPropertyNames().filter { storedDownloadsKey.matches(it) }.map { properties.getProperty(it) }
    if (payloads.isEmpty() || payloads.any { it.isNullOrBlank() }) return DownloadRecordsLoad.Missing to emptyList()
    val records = payloads.map { payload ->
        decodeStoredDownloadItemsOrNull(payload) ?: return DownloadRecordsLoad.Failed to emptyList()
    }
    return DownloadRecordsLoad.Loaded to records.flatten()
}
