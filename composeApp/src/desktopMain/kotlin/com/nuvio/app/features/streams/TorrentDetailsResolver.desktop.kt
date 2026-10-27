package com.nuvio.app.features.streams

import androidx.compose.runtime.Composable
import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.features.p2p.P2pStreamingEngine
import com.nuvio.app.features.p2p.TorrentSelectionFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

@Composable
internal actual fun rememberPlatformTorrentDetailsResolver(): TorrentDetailsResolver? =
    if (AppFeaturePolicy.p2pEnabled) DesktopTorrentDetailsResolver else null

/** Metadata only: no stream URL is opened and no video probe is started. */
internal object DesktopTorrentDetailsResolver : TorrentDetailsResolver {
    override suspend fun resolve(stream: StreamItem, episode: StreamEpisodeContext): TorrentSourceDetails =
        torrentDetailsPermits.withPermit { withContext(Dispatchers.IO) {
            var hash: String? = null
            P2pStreamingEngine.incrementActiveDownloads()
            try {
                withTimeout(30_000) {
                    P2pStreamingEngine.ensureTorrServerRunning()
                    val magnet = stream.torrentMagnetUri ?: P2pStreamingEngine.buildP2pMagnet(
                        checkNotNull(stream.p2pInfoHash), stream.p2pTrackers)
                    hash = checkNotNull(P2pStreamingEngine.addTorrent(magnet))
                    var files = P2pStreamingEngine.torrentFiles(checkNotNull(hash))
                    while (files.isEmpty()) {
                        delay(300)
                        files = P2pStreamingEngine.torrentFiles(checkNotNull(hash))
                    }
                    resolveTorrentSourceDetails(files.map { TorrentSelectionFile(it.id - 1, it.path, it.length) }, stream, episode)
                }
            } finally {
                withContext(NonCancellable) {
                    try { hash?.let { P2pStreamingEngine.dropTorrent(it) } }
                    finally { P2pStreamingEngine.decrementActiveDownloads() }
                }
            }
        } }
}
