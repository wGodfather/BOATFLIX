package com.nuvio.app.features.downloads

import com.nuvio.app.features.p2p.TorrentSelectionFile

/** What only some platforms offer for downloads: a queue with a limit, a chosen folder, season packs. */
internal expect object DownloadsPlatformOptions {
    /**
     * True where at most a chosen number of downloads run at once and the rest wait in a queue.
     * False where a waiting download could only start while the app is in the foreground: there
     * every download starts at once, as before.
     */
    val limitsConcurrentDownloads: Boolean

    /** True where the user can choose the folder new downloads are saved to. */
    val supportsCustomFolder: Boolean

    /** True where a torrent's file table can be read to queue the other episodes of a season. */
    val supportsSeasonDownload: Boolean

    /** The app's own downloads folder, for display. */
    fun defaultFolderPath(): String

    /** Opens a folder dialog titled [title]; the chosen folder's absolute path, or null when cancelled. */
    fun pickFolder(title: String, currentPath: String?): String?

    /** True when [path] is an existing folder the app can write to. */
    fun isUsableFolder(path: String): Boolean

    /** The file table of [item]'s torrent. Metadata only: nothing is downloaded. Throws when it cannot be read. */
    suspend fun torrentFiles(item: DownloadItem): List<TorrentSelectionFile>
}
