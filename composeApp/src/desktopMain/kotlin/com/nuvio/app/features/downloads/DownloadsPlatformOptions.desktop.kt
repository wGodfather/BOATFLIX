package com.nuvio.app.features.downloads

import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.core.i18n.localizedP2pMetadataUnavailable
import com.nuvio.app.core.storage.DesktopStorage
import com.nuvio.app.features.p2p.P2pStreamingEngine
import com.nuvio.app.features.p2p.TorrentSelectionFile
import java.awt.KeyboardFocusManager
import java.io.File
import java.nio.file.Files
import javax.swing.JFileChooser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** How long the file table of a torrent may take to arrive before the season lookup gives up. */
private const val TorrentFilesTimeoutMs = 30_000L

internal actual object DownloadsPlatformOptions {
    actual val limitsConcurrentDownloads: Boolean = true

    actual val supportsCustomFolder: Boolean = true

    actual val supportsSeasonDownload: Boolean
        get() = AppFeaturePolicy.p2pEnabled

    actual fun defaultFolderPath(): String =
        DesktopStorage.rootDir.resolve("downloads").toAbsolutePath().toString()

    /** Blocks until the dialog closes; call it from the UI thread (the dialog pumps its events itself). */
    actual fun pickFolder(title: String, currentPath: String?): String? {
        val start = currentPath?.let(::File)?.takeIf { it.isDirectory } ?: File(defaultFolderPath())
        val chooser = JFileChooser(start).apply {
            dialogTitle = title
            fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
            isMultiSelectionEnabled = false
            isAcceptAllFileFilterUsed = false
        }
        val parent = KeyboardFocusManager.getCurrentKeyboardFocusManager().activeWindow
        if (chooser.showDialog(parent, title) != JFileChooser.APPROVE_OPTION) return null
        return chooser.selectedFile?.absolutePath
    }

    actual fun isUsableFolder(path: String): Boolean = isUsableDownloadFolder(File(path))

    /**
     * Metadata only, like the source details lookup: the torrent is added, its file table read and
     * the lease given back. A download of the same torrent that is running keeps its own lease.
     */
    actual suspend fun torrentFiles(item: DownloadItem): List<TorrentSelectionFile> = withContext(Dispatchers.IO) {
        var hash: String? = null
        P2pStreamingEngine.incrementActiveDownloads()
        try {
            // A plain failure, not a cancellation: the caller reports it instead of ending silently.
            withTimeoutOrNull(TorrentFilesTimeoutMs) {
                P2pStreamingEngine.ensureTorrServerRunning()
                val magnet = if (item.sourceUrl.startsWith("magnet:", ignoreCase = true)) {
                    item.sourceUrl
                } else {
                    P2pStreamingEngine.buildP2pMagnet(
                        checkNotNull(item.p2pInfoHash) { "Missing magnet or infoHash for torrent download" },
                        item.p2pTrackers,
                    )
                }
                val added = checkNotNull(P2pStreamingEngine.addTorrent(magnet)) { "Failed to add torrent to TorrServer" }
                hash = added
                var files = P2pStreamingEngine.torrentFiles(added)
                while (files.isEmpty()) {
                    delay(300)
                    files = P2pStreamingEngine.torrentFiles(added)
                }
                // TorrServer IDs are one-based; the selection works on the zero-based torrent index.
                files.map { TorrentSelectionFile(it.id - 1, it.path, it.length) }
            } ?: error(localizedP2pMetadataUnavailable())
        } finally {
            withContext(NonCancellable) {
                try {
                    hash?.let { P2pStreamingEngine.dropTorrent(it) }
                } finally {
                    P2pStreamingEngine.decrementActiveDownloads()
                }
            }
        }
    }
}

/** An existing folder the app can write to. */
internal fun isUsableDownloadFolder(directory: File): Boolean =
    runCatching { directory.isDirectory && Files.isWritable(directory.toPath()) }.getOrDefault(false)
