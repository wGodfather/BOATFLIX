package com.nuvio.app.features.downloads

import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.p2p.TorrentSelectionFile
import com.nuvio.app.features.p2p.isVideo
import com.nuvio.app.features.p2p.selectTorrentFile

/** One episode of a season as the series details list it. */
internal data class SeasonEpisodeInfo(
    val videoId: String,
    val episodeNumber: Int,
    val title: String? = null,
    val thumbnail: String? = null,
)

/** One more episode of a download's season that the same torrent holds as a file of its own. */
internal data class SeasonDownloadEpisode(
    val videoId: String,
    val episodeNumber: Int,
    val episodeTitle: String?,
    val episodeThumbnail: String?,
    /** The original, zero-based index of the episode's file in the torrent. */
    val fileIndex: Int,
    val filePath: String,
    val fileBytes: Long,
)

/**
 * The other episodes of [source]'s season that its torrent holds, in episode order. An episode
 * qualifies only when exactly one video file is named for exactly that episode (the rule a single
 * download uses, see [selectTorrentFile]); nothing is guessed from file sizes or positions.
 * Episodes that are in [existing] already, the source's own file, and a file two episodes would
 * share are left out. Empty for anything but an episode from a torrent with several videos.
 */
internal fun planSeasonDownload(
    source: DownloadItem,
    files: List<TorrentSelectionFile>,
    seasonEpisodes: List<SeasonEpisodeInfo>,
    existing: List<DownloadItem>,
): List<SeasonDownloadEpisode> {
    val season = source.seasonNumber ?: return emptyList()
    val sourceEpisode = source.episodeNumber ?: return emptyList()
    if (!source.isP2pDownload || files.count { it.isVideo() } < 2) return emptyList()

    val parentMetaId = source.parentMetaId.trim()
    val taken = existing
        .filter { it.parentMetaId.trim() == parentMetaId && it.seasonNumber == season }
        .mapNotNull { it.episodeNumber }
        .toSet() + sourceEpisode
    val located = seasonEpisodes
        .filter { it.episodeNumber !in taken }
        .distinctBy { it.episodeNumber }
        .sortedBy { it.episodeNumber }
        .mapNotNull { episode ->
            runCatching { selectTorrentFile(files, season = season, episode = episode.episodeNumber) }
                .getOrNull()
                ?.let { file -> episode to file }
        }
    val shared = located.groupingBy { (_, file) -> file.index }.eachCount().filterValues { it > 1 }.keys
    return located
        .filter { (_, file) -> file.index != source.selectedTorrentFileIndex && file.index !in shared }
        .map { (episode, file) ->
            SeasonDownloadEpisode(
                videoId = episode.videoId,
                episodeNumber = episode.episodeNumber,
                episodeTitle = episode.title?.trim()?.takeIf { it.isNotEmpty() },
                episodeThumbnail = episode.thumbnail,
                fileIndex = file.index,
                filePath = file.path,
                fileBytes = file.size,
            )
        }
}

internal object SeasonDownloads {
    /**
     * True for a torrent episode whose pack is known to hold more than its own file (both sizes are
     * recorded once the transfer has picked its file), where the platform can read the file table.
     */
    fun isOfferedFor(item: DownloadItem): Boolean {
        if (!DownloadsPlatformOptions.supportsSeasonDownload || !item.isEpisode || !item.isP2pDownload) return false
        val fileBytes = item.totalBytes?.takeIf { it > 0L } ?: return false
        return (item.torrentPackBytes ?: 0L) > fileBytes
    }

    /**
     * Reads [source]'s torrent file table and the season's episode list and returns what
     * [planSeasonDownload] finds. Throws when either cannot be read; nothing is queued here.
     */
    suspend fun plan(source: DownloadItem): List<SeasonDownloadEpisode> {
        val season = checkNotNull(source.seasonNumber) { "Not an episode download" }
        val files = DownloadsPlatformOptions.torrentFiles(source)
        check(files.isNotEmpty()) { "The torrent file table is empty" }
        val meta = checkNotNull(MetaDetailsRepository.fetch(source.parentMetaType, source.parentMetaId)) {
            "The series details are unavailable"
        }
        val episodes = meta.videos.mapNotNull { video ->
            val number = video.episode
            if (video.season != season || number == null) null
            else SeasonEpisodeInfo(video.id, number, video.title, video.thumbnail)
        }
        return planSeasonDownload(source, files, episodes, DownloadsRepository.uiState.value.items)
    }
}
