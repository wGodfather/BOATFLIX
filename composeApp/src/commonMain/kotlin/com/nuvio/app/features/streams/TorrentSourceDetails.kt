package com.nuvio.app.features.streams

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import com.nuvio.app.features.downloads.DownloadItem
import com.nuvio.app.features.downloads.matchesSource
import com.nuvio.app.features.p2p.TorrentSelectionFile
import com.nuvio.app.features.p2p.isVideo
import com.nuvio.app.features.p2p.selectTorrentFile
import kotlinx.coroutines.sync.Semaphore

/** Facts from the torrent file table, never inferred from a provider's display size. */
data class TorrentSourceDetails(
    val filename: String,
    val fileIndex: Int,
    val fileBytes: Long?,
    val packBytes: Long?,
    val videoFileCount: Int? = null,
    val season: Int? = null,
    val episode: Int? = null,
)

internal data class StreamEpisodeContext(val title: String, val season: Int, val episode: Int) {
    val label: String get() = "$title — S${season.toString().padStart(2, '0')}E${episode.toString().padStart(2, '0')}"
}

internal val LocalStreamEpisodeContext = staticCompositionLocalOf<StreamEpisodeContext?> { null }
internal fun interface TorrentDetailsResolver {
    suspend fun resolve(stream: StreamItem, episode: StreamEpisodeContext): TorrentSourceDetails
}
internal val LocalTorrentDetailsResolver = staticCompositionLocalOf<TorrentDetailsResolver?> { null }
internal val torrentDetailsPermits = Semaphore(2)

@Composable
internal expect fun rememberPlatformTorrentDetailsResolver(): TorrentDetailsResolver?

internal fun resolveTorrentSourceDetails(
    files: List<TorrentSelectionFile>, stream: StreamItem, episode: StreamEpisodeContext,
): TorrentSourceDetails {
    val selected = selectTorrentFile(files, stream.p2pFileIdx, stream.behaviorHints.filename, episode.season, episode.episode)
    return torrentSourceDetails(files, selected, episode.season, episode.episode)
}

internal fun torrentSourceDetails(
    files: List<TorrentSelectionFile>, selected: TorrentSelectionFile, season: Int?, episode: Int?,
): TorrentSourceDetails {
    var total = 0L
    val totalKnown = files.all { file ->
        if (file.size < 0 || Long.MAX_VALUE - total < file.size) false
        else { total += file.size; true }
    }
    return TorrentSourceDetails(selected.path, selected.index, selected.size.takeIf { it > 0 },
        total.takeIf { totalKnown && it > 0 }, files.count { it.isVideo() }, season, episode)
}

/** Download facts belong only to this source and this episode, even for a shared season magnet. */
internal fun knownTorrentSourceDetails(
    stream: StreamItem, episode: StreamEpisodeContext, download: DownloadItem?,
): TorrentSourceDetails? {
    val saved = download?.takeIf {
        it.seasonNumber == episode.season && it.episodeNumber == episode.episode &&
            it.matchesSource(stream) && !it.selectedTorrentFilename.isNullOrBlank()
    }
    if (saved != null) return TorrentSourceDetails(checkNotNull(saved.selectedTorrentFilename),
        saved.selectedTorrentFileIndex ?: -1, saved.totalBytes?.takeIf { it > 0 },
        saved.torrentPackBytes?.takeIf { it > 0 }, season = episode.season, episode = episode.episode)
    return stream.torrentSourceDetails?.takeIf { it.season == episode.season && it.episode == episode.episode }
}

internal enum class TorrentPackageKind { SingleEpisode, Season, MultipleSeasons, Package, Unknown }

internal fun torrentPackageKind(stream: StreamItem, details: TorrentSourceDetails?): TorrentPackageKind {
    if (details?.videoFileCount == 1) return TorrentPackageKind.SingleEpisode
    val title = stream.streamLabel
    if (Regex("(?i)(?<![a-z0-9])s\\d{1,2}[ ._]*[-–][ ._]*s?\\d{1,2}(?!\\d)").containsMatchIn(title))
        return TorrentPackageKind.MultipleSeasons
    val hasSeason = Regex("(?i)(?<![a-z0-9])(?:s|season[ ._-]*|sezon[ ._-]*)\\d{1,2}(?!\\d)").containsMatchIn(title)
    val hasEpisode = Regex("(?i)(?:s\\d{1,2}[ ._-]*e\\d{1,3}|\\d{1,2}x\\d{1,3})").containsMatchIn(title)
    if (hasSeason && !hasEpisode) return TorrentPackageKind.Season
    if ((details?.videoFileCount ?: 0) > 1 ||
        (details?.packBytes != null && details.fileBytes != null && details.packBytes > details.fileBytes))
        return TorrentPackageKind.Package
    return TorrentPackageKind.Unknown
}
