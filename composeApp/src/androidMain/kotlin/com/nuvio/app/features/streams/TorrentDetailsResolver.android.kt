package com.nuvio.app.features.streams

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.features.p2p.TorrentSelectionFile
import com.nuvio.app.features.p2p.P2pTorrentProfile
import com.nuvio.app.features.p2p.buildNuvioEngineConfig
import com.nuvio.app.features.p2p.buildP2pMagnetUri
import com.nuvio.engine.NuvioEngine
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

@Composable
internal actual fun rememberPlatformTorrentDetailsResolver(): TorrentDetailsResolver? {
    val context = LocalContext.current.applicationContext
    return remember(context) { if (AppFeaturePolicy.p2pEnabled) AndroidTorrentDetailsResolver(context) else null }
}

/** A short-lived metadata session cannot stop or reconfigure playback/download engines. */
private class AndroidTorrentDetailsResolver(private val context: Context) : TorrentDetailsResolver {
    override suspend fun resolve(stream: StreamItem, episode: StreamEpisodeContext): TorrentSourceDetails =
        torrentDetailsPermits.withPermit { withContext(Dispatchers.IO) {
            val parent = File(context.cacheDir, "torrent-source-details").apply { check(isDirectory || mkdirs()) }
            val directory = File.createTempFile("lookup-", "", parent).apply { check(delete() && mkdir()) }
            var engine: NuvioEngine? = null
            try {
                withTimeout(30_000) {
                    val state = File(directory, "state").apply { check(mkdir()) }
                    val cache = File(directory, "cache").apply { check(mkdir()) }
                    val active = NuvioEngine.create(buildNuvioEngineConfig(state, cache,
                        uploadEnabled = false, torrentProfile = P2pTorrentProfile.SOFT,
                        diskCacheCapacityBytes = 0L)).also { engine = it }
                    val magnet = stream.torrentMagnetUri ?: buildP2pMagnetUri(checkNotNull(stream.p2pInfoHash), stream.p2pTrackers)
                    val torrentId = active.addMagnet(magnet)
                    var files = active.files(torrentId)
                    while (files.isEmpty()) {
                        delay(300)
                        files = active.files(torrentId)
                    }
                    val selected = resolveTorrentSourceDetails(files.filterNot { it.pathTruncated }
                        .map { TorrentSelectionFile(it.index, it.path, it.size) }, stream, episode)
                    val allFiles = files.map { TorrentSelectionFile(it.index, it.path, it.size) }
                    torrentSourceDetails(allFiles, allFiles.single { it.index == selected.fileIndex },
                        episode.season, episode.episode).let { details ->
                        if (files.any { it.pathTruncated }) details.copy(videoFileCount = null) else details
                    }
                }
            } finally {
                withContext(NonCancellable) {
                    try { engine?.shutdown() } finally { directory.deleteRecursively() }
                }
            }
        } }
}
