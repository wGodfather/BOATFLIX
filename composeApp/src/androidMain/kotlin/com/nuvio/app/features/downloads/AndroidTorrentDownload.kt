package com.nuvio.app.features.downloads

import android.content.Context
import com.nuvio.app.core.i18n.localizedDownloadIncompleteSize
import com.nuvio.app.features.p2p.P2pSettingsRepository
import com.nuvio.app.features.p2p.buildNuvioEngineConfig
import com.nuvio.app.features.p2p.buildP2pMagnetUri
import com.nuvio.app.features.p2p.deviceTotalRamBytes
import com.nuvio.app.features.p2p.engineMemoryCacheBytes
import com.nuvio.app.features.p2p.isNetworkMetered
import com.nuvio.app.features.p2p.prepareEpisodeAwareStream
import com.nuvio.app.features.p2p.uploadAllowed
import com.nuvio.engine.NuvioEngine
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

internal data class AndroidTorrentDownloadRoute(val url: String, val fileSize: Long, val fileIndex: Int = 0,
    val filename: String? = null, val packBytes: Long? = null)

internal interface AndroidTorrentDownloadSession {
    suspend fun prepare(item: DownloadItem): AndroidTorrentDownloadRoute
    suspend fun close()
}

/** A download owns its engine and route; player stop/reconfiguration cannot close them. */
internal class NuvioEngineDownloadSession(private val context: Context) : AndroidTorrentDownloadSession {
    private var engine: NuvioEngine? = null
    private var streamId: String? = null

    override suspend fun prepare(item: DownloadItem): AndroidTorrentDownloadRoute = withContext(Dispatchers.IO) {
        check(engine == null)
        val (state, cache) = androidTorrentDownloadDirectories(context, item.fileName)
        check(state.isDirectory || state.mkdirs()) { "Cannot create torrent state directory" }
        check(cache.isDirectory || cache.mkdirs()) { "Cannot create torrent cache directory" }
        P2pSettingsRepository.ensureLoaded()
        val settings = P2pSettingsRepository.uiState.value
        val activeEngine = NuvioEngine.create(buildNuvioEngineConfig(
            stateDirectory = state,
            cacheDirectory = cache,
            uploadEnabled = settings.uploadAllowed(isNetworkMetered(context)),
            torrentProfile = settings.torrentProfile,
            diskCacheCapacityBytes = settings.cacheSize.bytes,
            memoryCacheCapacityBytes = engineMemoryCacheBytes(deviceTotalRamBytes(context)),
        )).also { engine = it }
        val magnet = item.sourceUrl.takeIf { it.startsWith("magnet:", ignoreCase = true) }
            ?: buildP2pMagnetUri(checkNotNull(item.p2pInfoHash) { "Torrent hash is missing" }, item.p2pTrackers)
        val torrentId = activeEngine.addMagnet(magnet)
        val stream = activeEngine.prepareEpisodeAwareStream(
            torrentId = torrentId,
            fileIndex = item.p2pFileIdx,
            filenameHint = item.p2pFilename,
            season = item.seasonNumber,
            episode = item.episodeNumber,
        )
        streamId = stream.id
        val files = activeEngine.files(torrentId)
        AndroidTorrentDownloadRoute(stream.url, stream.fileSize, stream.fileIndex,
            files.singleOrNull { it.index == stream.fileIndex }?.path,
            files.sumOf { it.size }.takeIf { it > 0 })
    }

    override suspend fun close() {
        val activeEngine = engine ?: return
        engine = null
        try {
            streamId?.let { activeEngine.stopStream(it) }
        } finally {
            streamId = null
            activeEngine.shutdown()
        }
    }
}

/** A torrent download's own engine state and piece cache (state, cache), kept across pause and resume. */
internal fun androidTorrentDownloadDirectories(context: Context, fileName: String): Pair<File, File> {
    val key = MessageDigest.getInstance("SHA-256").digest(fileName.toByteArray())
        .joinToString("") { "%02x".format(it) }
    return File(context.noBackupFilesDir, "download-torrents/$key") to File(context.cacheDir, "download-torrents/$key")
}

internal suspend fun transferAndroidTorrentDownload(
    item: DownloadItem,
    directory: File,
    validator: String?,
    session: AndroidTorrentDownloadSession,
    client: OkHttpClient = downloadHttpClient,
    onHeaders: (Long?, String?) -> Unit,
    onProgress: (Long, Long?) -> Unit,
    onFileSelected: (TorrentDownloadSelection) -> Unit = {},
): File {
    try {
        val route = session.prepare(item)
        route.filename?.let { onFileSelected(TorrentDownloadSelection(it, route.fileIndex, route.fileSize, route.packBytes)) }
        val url = route.url.toHttpUrl()
        require(url.host in setOf("127.0.0.1", "localhost", "::1")) { "Torrent engine returned a non-local route" }
        check(directory.isDirectory || directory.mkdirs()) { "Cannot create downloads directory" }
        require(File(item.fileName).name == item.fileName && item.fileName.isNotBlank())
        bindTorrentDownloadPartial(
            File(directory, "${item.fileName}.part"),
            "v1:${item.p2pInfoHash ?: item.sourceUrl}:${route.fileIndex}:${route.fileSize}:${item.seasonNumber}:${item.episodeNumber}",
        )
        return transferAndroidDownload(
            // Persist the original magnet in the transfer store, never the ephemeral engine URL.
            item = item.copy(sourceUrl = route.url, sourceHeaders = emptyMap()),
            directory = directory,
            validator = validator,
            client = client,
            // The engine keeps its own copy of every piece until the download has finished.
            storedCopies = 2,
            onHeaders = { total, responseValidator ->
                if (total != null && route.fileSize > 0L && total != route.fileSize) {
                    throw IOException("Torrent response size does not match the selected file")
                }
                onHeaders(total ?: route.fileSize.takeIf { it > 0L }, responseValidator)
            },
            onProgress = { bytes, total ->
                check(route.fileSize <= 0 || bytes <= route.fileSize) { localizedDownloadIncompleteSize() }
                onProgress(bytes, total ?: route.fileSize.takeIf { it > 0 })
            },
        ).also { file ->
            check(route.fileSize <= 0 || file.length() == route.fileSize) { localizedDownloadIncompleteSize() }
        }
    } finally {
        withContext(NonCancellable + Dispatchers.IO) { session.close() }
    }
}
