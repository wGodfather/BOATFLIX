package com.nuvio.app.features.downloads

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Download preferences of this device (not of one profile: every profile shares the transfers and the disk). */
@Serializable
internal data class DownloadsSettings(
    val maxConcurrentDownloads: Int = DefaultMaxConcurrentDownloads,
    /** Absolute path of the folder new downloads are saved to; null for the app's own folder. */
    val downloadFolder: String? = null,
)

private val downloadsSettingsJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

/** The stored settings; the defaults when nothing readable is stored. The number is kept in range. */
internal fun decodeDownloadsSettings(payload: String?): DownloadsSettings {
    val stored = payload?.trim()?.takeIf { it.isNotEmpty() }
        ?.let { runCatching { downloadsSettingsJson.decodeFromString<DownloadsSettings>(it) }.getOrNull() }
        ?: DownloadsSettings()
    return stored.copy(
        maxConcurrentDownloads = stored.maxConcurrentDownloads.coerceIn(MaxConcurrentDownloadsRange),
        downloadFolder = stored.downloadFolder?.trim()?.takeIf { it.isNotEmpty() },
    )
}

internal fun encodeDownloadsSettings(settings: DownloadsSettings): String =
    downloadsSettingsJson.encodeToString(settings)

internal object DownloadsSettingsRepository {
    private val lock = SynchronizedObject()
    private var loaded = false
    private val _uiState = MutableStateFlow(DownloadsSettings())
    val uiState: StateFlow<DownloadsSettings> = _uiState.asStateFlow()

    /** Loads on first use. Read from downloader callbacks on IO threads as well as from the UI. */
    fun current(): DownloadsSettings = synchronized(lock) {
        if (!loaded) {
            loaded = true
            _uiState.value = decodeDownloadsSettings(runCatching { DownloadsStorage.loadSettingsPayload() }.getOrNull())
        }
        _uiState.value
    }

    fun setMaxConcurrentDownloads(value: Int) {
        save { it.copy(maxConcurrentDownloads = value.coerceIn(MaxConcurrentDownloadsRange)) }
        DownloadsRepository.onConcurrentDownloadLimitChanged()
    }

    /** [path] null returns to the app's own folder. Only downloads added from now on are affected. */
    fun setDownloadFolder(path: String?) {
        save { it.copy(downloadFolder = path?.trim()?.takeIf { value -> value.isNotEmpty() }) }
    }

    private fun save(change: (DownloadsSettings) -> DownloadsSettings) {
        current()
        synchronized(lock) {
            val updated = change(_uiState.value)
            if (updated == _uiState.value) return@synchronized
            _uiState.value = updated
            DownloadsStorage.saveSettingsPayload(encodeDownloadsSettings(updated))
        }
    }
}
