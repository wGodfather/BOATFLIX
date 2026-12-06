package com.nuvio.app.features.downloads

import com.nuvio.app.features.p2p.TorrentSelectionFile

/** iOS keeps today's behaviour: every download starts at once, in the app's own folder, no season packs. */
internal actual object DownloadsPlatformOptions {
    actual val limitsConcurrentDownloads: Boolean = false

    actual val supportsCustomFolder: Boolean = false

    actual val supportsSeasonDownload: Boolean = false

    actual fun defaultFolderPath(): String = ""

    actual fun pickFolder(title: String, currentPath: String?): String? = null

    actual fun isUsableFolder(path: String): Boolean = true

    actual suspend fun torrentFiles(item: DownloadItem): List<TorrentSelectionFile> = emptyList()
}
