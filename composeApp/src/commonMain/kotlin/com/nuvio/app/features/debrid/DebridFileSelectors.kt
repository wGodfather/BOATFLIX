package com.nuvio.app.features.debrid

import com.nuvio.app.features.p2p.TorrentSelectionFile
import com.nuvio.app.features.p2p.filesOfEpisode
import com.nuvio.app.features.p2p.selectTorrentFile
import com.nuvio.app.features.streams.StreamClientResolve

internal class TorboxFileSelector {
    fun selectFile(
        files: List<TorboxTorrentFileDto>,
        resolve: StreamClientResolve,
        season: Int?,
        episode: Int?,
    ): TorboxTorrentFileDto? {
        val playable = files.filter { it.isPlayableVideo() }
        if (playable.isEmpty()) return null

        val wantedSeason = season ?: resolve.season
        val wantedEpisode = episode ?: resolve.episode
        if (wantedSeason != null && wantedEpisode != null) {
            return files.episodeFile(playable, resolve, wantedSeason, wantedEpisode, path = { it.fullPath() }, size = { it.size })
        }
        val names = resolve.specificFileNames()
        if (names.isNotEmpty()) {
            playable.firstNameMatch(names) { it.displayName() }?.let {
                return it
            }
        }

        resolve.fileIdx?.let { fileIdx ->
            files.getOrNull(fileIdx)?.takeIf { it.isPlayableVideo() }?.let {
                return it
            }
            if (fileIdx > 0) {
                files.getOrNull(fileIdx - 1)?.takeIf { it.isPlayableVideo() }?.let {
                    return it
                }
            }
            playable.firstOrNull { it.id == fileIdx }?.let {
                return it
            }
        }

        return playable.maxByOrNull { it.size ?: 0L }
    }

    private fun TorboxTorrentFileDto.isPlayableVideo(): Boolean {
        val mime = mimeType.orEmpty().lowercase()
        if (mime.startsWith("video/")) return true
        return displayName().lowercase().hasVideoExtension()
    }
}

internal class RealDebridFileSelector {
    fun selectFile(
        files: List<RealDebridTorrentFileDto>,
        resolve: StreamClientResolve,
        season: Int?,
        episode: Int?,
    ): RealDebridTorrentFileDto? {
        val playable = files.filter { it.isPlayableVideo() }
        if (playable.isEmpty()) return null

        val wantedSeason = season ?: resolve.season
        val wantedEpisode = episode ?: resolve.episode
        if (wantedSeason != null && wantedEpisode != null) {
            return files.episodeFile(playable, resolve, wantedSeason, wantedEpisode, path = { it.path.orEmpty() }, size = { it.bytes })
        }
        val names = resolve.specificFileNames()
        if (names.isNotEmpty()) {
            playable.firstNameMatch(names) { it.displayName() }?.let {
                return it
            }
        }

        resolve.fileIdx?.let { fileIdx ->
            files.getOrNull(fileIdx)?.takeIf { it.isPlayableVideo() }?.let {
                return it
            }
            if (fileIdx > 0) {
                files.getOrNull(fileIdx - 1)?.takeIf { it.isPlayableVideo() }?.let {
                    return it
                }
            }
            playable.firstOrNull { it.id == fileIdx }?.let {
                return it
            }
        }

        return playable.maxByOrNull { it.bytes ?: 0L }
    }

    private fun RealDebridTorrentFileDto.isPlayableVideo(): Boolean =
        displayName().lowercase().hasVideoExtension()
}

internal class PremiumizeDirectDownloadFileSelector {
    fun selectFile(
        files: List<PremiumizeDirectDownloadFileDto>,
        resolve: StreamClientResolve,
        season: Int?,
        episode: Int?,
    ): PremiumizeDirectDownloadFileDto? {
        val playable = files.filter { it.isPlayableVideo() }
        if (playable.isEmpty()) return null

        val wantedSeason = season ?: resolve.season
        val wantedEpisode = episode ?: resolve.episode
        if (wantedSeason != null && wantedEpisode != null) {
            return files.episodeFile(playable, resolve, wantedSeason, wantedEpisode, path = { it.path.orEmpty() }, size = { it.size })
        }
        val names = resolve.specificFileNames()
        if (names.isNotEmpty()) {
            playable.firstNameMatch(names) { it.displayName() }?.let {
                return it
            }
        }

        resolve.fileIdx?.let { fileIdx ->
            files.getOrNull(fileIdx)?.takeIf { it.isPlayableVideo() }?.let {
                return it
            }
            if (fileIdx > 0) {
                files.getOrNull(fileIdx - 1)?.takeIf { it.isPlayableVideo() }?.let {
                    return it
                }
            }
        }

        return playable.maxByOrNull { it.size ?: 0L }
    }

    private fun PremiumizeDirectDownloadFileDto.isPlayableVideo(): Boolean =
        !link.isNullOrBlank() && displayName().lowercase().hasVideoExtension()
}

internal fun PremiumizeDirectDownloadFileDto.displayName(): String =
    path.orEmpty().substringAfterLast('/').substringAfterLast('\\').ifBlank { path.orEmpty() }

/** The path inside the torrent: the folders may carry the season ("Season 1/03 - Pilot.mkv"). */
private fun TorboxTorrentFileDto.fullPath(): String =
    listOfNotNull(absolutePath, name, shortName).filter { it.isNotBlank() }.maxByOrNull { path -> path.count { it == '/' } }.orEmpty()

/**
 * The file of the wanted episode, chosen by the rule the torrent player uses ([selectTorrentFile]). Null when the
 * pack does not have it, or not recognisably: another episode must never play in its place. Of several files for the
 * episode the one the source names wins, then the first.
 */
private fun <T> List<T>.episodeFile(
    playable: List<T>,
    resolve: StreamClientResolve,
    season: Int,
    episode: Int,
    path: (T) -> String,
    size: (T) -> Long?,
): T? {
    val videos = mapIndexedNotNull { index, file ->
        // A service may call a file a video that has no video extension; the rule goes by the extension.
        val name = path(file).let { if (it.lowercase().hasVideoExtension()) it else "$it.mkv" }
        if (file in playable) TorrentSelectionFile(index, name, size(file) ?: 0L) else null
    }
    val filename = resolve.filename ?: resolve.stream?.raw?.filename
    val selected = runCatching { selectTorrentFile(videos, resolve.fileIdx, filename, season, episode) }.getOrNull()
        ?: filesOfEpisode(videos, season, episode).let { versions ->
            versions.firstOrNull { it.path.normalizedName() == filename?.normalizedName() } ?: versions.firstOrNull()
        }
    return selected?.let { get(it.index) }
}

private fun String.normalizedName(): String =
    substringAfterLast('/')
        .substringBeforeLast('.')
        .lowercase()
        .replace(Regex("[^a-z0-9]+"), " ")
        .trim()

private fun StreamClientResolve.specificFileNames(): List<String> {
    val raw = stream?.raw
    return listOfNotNull(
        filename,
        raw?.filename,
        raw?.parsed?.rawTitle?.takeIf { it.lowercase().hasVideoExtension() },
        torrentName?.takeIf { it.lowercase().hasVideoExtension() },
    )
        .map { it.normalizedName() }
        .filter { it.isNotBlank() }
        .distinct()
}

private fun <T> List<T>.firstNameMatch(
    names: List<String>,
    displayName: (T) -> String,
): T? =
    firstOrNull { item -> displayName(item).normalizedName() in names } ?: firstOrNull { item ->
        val fileName = displayName(item).normalizedName()
        // A short name ("1.mkv", or one without Latin letters, which is empty here) is part of almost any other.
        names.any { name -> fileName.contains(name) || (fileName.length >= MIN_CONTAINED_NAME_LENGTH && name.contains(fileName)) }
    }

private const val MIN_CONTAINED_NAME_LENGTH = 4

private fun String.hasVideoExtension(): Boolean =
    videoExtensions.any { endsWith(it) }

private val videoExtensions = setOf(
    ".mp4",
    ".mkv",
    ".webm",
    ".avi",
    ".mov",
    ".m4v",
    ".ts",
    ".m2ts",
    ".wmv",
    ".flv",
)
