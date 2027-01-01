package com.nuvio.app.features.p2p

import com.nuvio.app.core.i18n.localizedP2pEpisodeMultipleFiles
import com.nuvio.app.core.i18n.localizedP2pEpisodeNotInPack
import com.nuvio.app.core.i18n.localizedP2pNoPlayableVideo

/** Index is always the original, zero-based torrent index, never the video list position. */
internal data class TorrentSelectionFile(val index: Int, val path: String, val size: Long)

private val videoExtensions = setOf("mkv", "mp4", "avi", "webm", "ts", "m2ts", "m4v", "mov", "wmv", "flv")
private val sampleMarker = Regex("(?i)(?:^|[/ ._\\-])(?:sample|trailer)(?:$|[/ ._\\-])")
private val episodeMarker = Regex("(?i)(?<![a-z0-9])(?:s(\\d{1,2})[ ._\\-]*e(\\d{1,3})|(\\d{1,2})x(\\d{1,3}))(?!\\d)")
private val seasonFolder = Regex("(?i)(?:^|[ ._\\-])(?:s|season[ ._\\-]*|sezon[ ._\\-]*)(\\d{1,2})(?=$|[ ._\\-])")
private val shortEpisode = Regex("(?i)^(?:e|episode[ ._\\-]*|bölüm[ ._\\-]*)?(\\d{1,3})(?=$|[ ._\\-])")

/**
 * The most episodes one file may combine ("S01E01E02", "S01E01-E04") and still be offered for one of them. A wider
 * range names a pack or a whole season in one file: playing it would start at its first episode every time.
 */
internal const val maxCombinedEpisodes = 4

private fun String.normalizedPath(): String = trim().replace('\\', '/').lowercase()
internal fun TorrentSelectionFile.isVideo(): Boolean {
    if (path.substringAfterLast('.', "").lowercase() !in videoExtensions) return false
    val normalized = path.normalizedPath()
    if (normalized.substringBeforeLast('/', "").split('/').any { it in setOf("sample", "samples", "trailer", "trailers") }) return false
    val name = normalized.substringAfterLast('/')
    // A series title can contain these words (e.g. Trailer Park Boys).
    // Sample/trailer markers for an episode must follow its episode identifier.
    val episode = episodeMarker.find(name)
    val labels = if (episode == null) name else name.substring(episode.range.last + 1)
    return !sampleMarker.containsMatchIn(labels)
}

private fun TorrentSelectionFile.folderSeason(): Int? =
    path.normalizedPath().substringBeforeLast('/', "").split('/').asReversed()
        .firstNotNullOfOrNull { folder ->
            seasonFolder.findAll(folder).map { it.groupValues[1].toInt() }.distinct().toList().singleOrNull()
        }

private fun TorrentSelectionFile.episodes(): Set<Pair<Int, Int>> {
    val path = path.normalizedPath()
    val name = path.substringAfterLast('/').substringBeforeLast('.')
    val result = mutableSetOf<Pair<Int, Int>>()
    val labelledName = if (episodeMarker.containsMatchIn(name)) name else
        path.substringBeforeLast('/', "").split('/').asReversed().firstOrNull { episodeMarker.containsMatchIn(it) }.orEmpty()
    episodeMarker.findAll(labelledName).forEach { match ->
        val season = (match.groups[1]?.value ?: match.groups[3]!!.value).toInt()
        val first = (match.groups[2]?.value ?: match.groups[4]!!.value).toInt()
        result += season to first
        // Combined files: S02E08E09, S02E08-E09 and 2x08-09.
        var tail = labelledName.substring(match.range.last + 1)
        // A release label is not an episode: "S01E03 - 720p", "S01E03-480p".
        val nextEpisode = Regex("^(e|[ ._]*-[ ._]*(?:e)?)(\\d{1,3})(?=e\\d|[^a-z0-9]|$)")
        while (true) {
            val next = nextEpisode.find(tail) ?: break
            val last = next.groupValues[2].toInt()
            // "S07E08 - 100" is episode 8 with the title "100". Spaced and without an "e", only the two-digit number of
            // one of the next few episodes continues it ("S02E07 - 08").
            val spacedNumber = next.groupValues[1].let { it.length > 1 && !it.endsWith('e') }
            if (spacedNumber && (next.groupValues[2].length != 2 || last - first !in 1 until maxCombinedEpisodes)) break
            if ('-' in next.groupValues[1] && last >= first && last - first <= 100) {
                (first..last).forEach { result += season to it }
            } else {
                result += season to last
            }
            tail = tail.substring(next.range.last + 1)
        }
    }
    if (result.isEmpty()) {
        val season = folderSeason()
        val episode = shortEpisode.find(name)?.groupValues?.get(1)?.toInt()
        if (season != null && episode != null) result += season to episode
    }
    return result
}

private fun List<TorrentSelectionFile>.carrying(target: Pair<Int, Int>): List<TorrentSelectionFile> =
    filter { it.episodes() == setOf(target) }.ifEmpty {
        filter { file -> file.episodes().let { target in it && it.size in 2..maxCombinedEpisodes } }
    }

/** Every video that says it is the episode; several when a pack has it in more than one version. */
internal fun filesOfEpisode(files: List<TorrentSelectionFile>, season: Int, episode: Int): List<TorrentSelectionFile> =
    files.filter { it.isVideo() }.carrying(season to episode)

/** Episode identity takes precedence over stale addon hints and largest-file fallbacks. */
internal fun selectTorrentFile(
    files: List<TorrentSelectionFile>,
    requestedIndex: Int? = null,
    filename: String? = null,
    season: Int? = null,
    episode: Int? = null,
): TorrentSelectionFile {
    val videos = files.filter { it.isVideo() }
    check(videos.isNotEmpty()) { localizedP2pNoPlayableVideo() }
    val target = if (season != null && episode != null) season to episode else null
    // A file of its own for the episode always wins. A combined file ("S02E07E08") starts at its first episode
    // (there is no chapter/time metadata to seek by), so it is offered only when no single-episode file exists
    // and it combines at most [maxCombinedEpisodes].
    val candidates = if (target == null) videos else videos.carrying(target)
    val hint = filename?.normalizedPath()?.takeIf { it.isNotBlank() }

    fun hinted(items: List<TorrentSelectionFile>): TorrentSelectionFile? {
        if (hint == null) return null
        return items.filter { it.path.normalizedPath() == hint }.singleOrNull()
            ?: items.filter { it.path.normalizedPath().substringAfterLast('/') == hint.substringAfterLast('/') }.singleOrNull()
    }

    if (target != null) {
        if (candidates.isNotEmpty()) {
            hinted(candidates)?.let { return it }
            candidates.singleOrNull()?.let { return it }
            candidates.singleOrNull { it.index == requestedIndex }?.let { return it }
            error(localizedP2pEpisodeMultipleFiles(target.first, target.second))
        }
        // Unlabelled single episodes and explicit addon file identities still work.
        // A contradictory episode label must never be overridden by a hint/index.
        val unlabelled = videos.filter { it.episodes().isEmpty() && (it.folderSeason() == null || it.folderSeason() == season) }
        hinted(unlabelled)?.let { return it }
        unlabelled.singleOrNull { it.index == requestedIndex }?.let { return it }
        if (videos.size == 1 && unlabelled.size == 1) return unlabelled.single()
        error(localizedP2pEpisodeNotInPack(target.first, target.second))
    }
    hinted(videos)?.let { return it }
    videos.singleOrNull { it.index == requestedIndex }?.let { return it }
    return videos.maxBy { it.size }
}
