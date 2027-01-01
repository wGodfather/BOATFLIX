package com.nuvio.app.features.settings.backup

import com.nuvio.app.core.sync.decodeSyncBoolean
import com.nuvio.app.core.sync.decodeSyncString
import com.nuvio.app.core.sync.encodeSyncBoolean
import com.nuvio.app.core.sync.encodeSyncString
import com.nuvio.app.features.p2p.P2pCacheSize
import com.nuvio.app.features.p2p.P2pSettingsRepository
import com.nuvio.app.features.p2p.P2pSettingsUiState
import com.nuvio.app.features.p2p.P2pTorrentProfile
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal const val P2P_FEATURE_KEY = "p2p_settings"

private const val KEY_UPLOAD = "enable_upload"
private const val KEY_HIDE_STATS = "hide_torrent_stats"
private const val KEY_PROFILE = "torrent_profile"
private const val KEY_CACHE_SIZE = "cache_size"
private const val KEY_METERED_UPLOAD_OFF = "disable_upload_on_metered"
private const val KEY_METERED_WARNING = "warn_on_metered"

/** Everything but the P2P switch itself: turning P2P on needs the viewer's consent on each device. */
internal fun P2pSettingsUiState.toBackupPayload(): JsonObject = buildJsonObject {
    put(KEY_UPLOAD, encodeSyncBoolean(enableUpload))
    put(KEY_HIDE_STATS, encodeSyncBoolean(hideTorrentStats))
    put(KEY_PROFILE, encodeSyncString(torrentProfile.name))
    put(KEY_CACHE_SIZE, encodeSyncString(cacheSize.name))
    put(KEY_METERED_UPLOAD_OFF, encodeSyncBoolean(disableUploadOnMetered))
    put(KEY_METERED_WARNING, encodeSyncBoolean(warnOnMetered))
}

internal fun applyP2pBackupPayload(payload: JsonObject) {
    payload.decodeSyncBoolean(KEY_UPLOAD)?.let(P2pSettingsRepository::setEnableUpload)
    payload.decodeSyncBoolean(KEY_HIDE_STATS)?.let(P2pSettingsRepository::setHideTorrentStats)
    payload.decodeSyncString(KEY_PROFILE)
        ?.let { name -> P2pTorrentProfile.entries.firstOrNull { it.name == name } }
        ?.let(P2pSettingsRepository::setTorrentProfile)
    payload.decodeSyncString(KEY_CACHE_SIZE)
        ?.let { name -> P2pCacheSize.entries.firstOrNull { it.name == name } }
        ?.let(P2pSettingsRepository::setCacheSize)
    payload.decodeSyncBoolean(KEY_METERED_UPLOAD_OFF)?.let(P2pSettingsRepository::setDisableUploadOnMetered)
    payload.decodeSyncBoolean(KEY_METERED_WARNING)?.let(P2pSettingsRepository::setWarnOnMetered)
}
