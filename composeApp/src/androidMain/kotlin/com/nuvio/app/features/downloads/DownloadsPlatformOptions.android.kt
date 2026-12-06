package com.nuvio.app.features.downloads

import com.nuvio.app.features.p2p.TorrentSelectionFile

/**
 * Android keeps starting every download at once: a waiting download would have to be scheduled when
 * a slot frees, and the system refuses a user-initiated transfer job scheduled while the app is in
 * the background. Downloads stay in the app's own folder, and season packs are not offered (each
 * torrent download runs its own engine, so a season without a queue would start them all).
 */
internal actual object DownloadsPlatformOptions {
    actual val limitsConcurrentDownloads: Boolean = false

    actual val supportsCustomFolder: Boolean = false

    actual val supportsSeasonDownload: Boolean = false

    actual fun defaultFolderPath(): String = ""

    actual fun pickFolder(title: String, currentPath: String?): String? = null

    actual fun isUsableFolder(path: String): Boolean = true

    actual suspend fun torrentFiles(item: DownloadItem): List<TorrentSelectionFile> = emptyList()
}
