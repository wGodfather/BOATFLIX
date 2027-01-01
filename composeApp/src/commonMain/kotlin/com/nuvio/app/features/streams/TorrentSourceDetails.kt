package com.nuvio.app.features.streams

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import com.nuvio.app.features.downloads.DownloadItem
import com.nuvio.app.features.downloads.matchesSource
import com.nuvio.app.features.p2p.TorrentSelectionFile
import com.nuvio.app.features.p2p.isVideo
import com.nuvio.app.features.p2p.selectTorrentFile
import kotlinx.coroutines.sync.Semaphore

/** Where a source's language list came from; probed tags always outrank a release-name guess. */
enum class LanguageSource { Probed, InferredFromTitle }

/** Facts from the torrent file table, never inferred from a provider's display size. */
data class TorrentSourceDetails(
    val filename: String,
    val fileIndex: Int,
    val fileBytes: Long?,
    val packBytes: Long?,
    val videoFileCount: Int? = null,
    val season: Int? = null,
    val episode: Int? = null,
    /** ISO 639-2 codes (`eng`, `tur`) or `mul` for a multi-audio release; empty when unknown. */
    val audioLanguages: List<String> = emptyList(),
    val subtitleLanguages: List<String> = emptyList(),
    val languageSource: LanguageSource? = null,
)

/** Audio and subtitle languages the card shows for a source, with their provenance. */
internal data class SourceLanguages(val audio: List<String>, val subtitles: List<String>, val source: LanguageSource)

/**
 * Probed languages (from the selected file's details or the verified media) win; a release-name
 * guess is only the fallback, and an `und`-only probe result does not block that fallback.
 */
internal fun sourceLanguages(stream: StreamItem, details: TorrentSourceDetails?): SourceLanguages? {
    fun informative(audio: List<String>, subtitles: List<String>) = audio.any { it != "und" } || subtitles.any { it != "und" }
    details?.takeIf { it.languageSource != null && informative(it.audioLanguages, it.subtitleLanguages) }
        ?.let { return SourceLanguages(it.audioLanguages, it.subtitleLanguages, checkNotNull(it.languageSource)) }
    stream.verifiedMedia?.takeIf { informative(it.audioLanguages, it.subtitleLanguages) }
        ?.let { return SourceLanguages(it.audioLanguages, it.subtitleLanguages, LanguageSource.Probed) }
    val (audio, subtitles) = inferLanguagesFromTitle(stream.streamLabel,
        listOfNotNull(stream.title, stream.behaviorHints.filename).joinToString(" "))
    if (audio.isNotEmpty() || subtitles.isNotEmpty()) return SourceLanguages(audio, subtitles, LanguageSource.InferredFromTitle)
    val undOnly = details?.takeIf { it.languageSource == LanguageSource.Probed }?.let { it.audioLanguages to it.subtitleLanguages }
        ?: stream.verifiedMedia?.let { it.audioLanguages to it.subtitleLanguages }
    return undOnly?.takeIf { it.first.isNotEmpty() || it.second.isNotEmpty() }
        ?.let { SourceLanguages(it.first, it.second, LanguageSource.Probed) }
}

/** ISO 639-2/T three-letter code for tags as ffprobe or release names spell them (`fre`, `ger`, `en`, `TR`). */
fun normalizeLanguageCode(code: String): String = when (val value = code.trim().lowercase()) {
    "en", "eng" -> "eng"; "tr", "tur" -> "tur"; "fr", "fre", "fra" -> "fra"; "de", "ger", "deu" -> "deu"
    "es", "spa" -> "spa"; "it", "ita" -> "ita"; "ru", "rus" -> "rus"; "ja", "jpn" -> "jpn"; "ko", "kor" -> "kor"
    "hi", "hin" -> "hin"; "pt", "por" -> "por"; "ar", "ara" -> "ara"; "zh", "chi", "zho" -> "zho"
    "nl", "dut", "nld" -> "nld"; "pl", "pol" -> "pol"; "mul", "multi", "dual" -> "mul"; "", "unknown" -> "und"
    else -> value
}

private class LanguageTokens(val code: String, val words: List<String>, val codes: List<String> = emptyList())

/**
 * Full names match case-insensitively (ASCII only, hence the explicit capitalised accented forms);
 * three-letter release codes only when written in capitals (`ENG`, never the Spanish word `por`).
 */
private val languageTokens = listOf(
    LanguageTokens("tur", listOf("Turkish", "Türkçe", "TÜRKÇE", "Turkce"), listOf("TUR")),
    LanguageTokens("eng", listOf("English"), listOf("ENG")),
    LanguageTokens("fra", listOf("TrueFrench", "French", "Français", "FRANÇAIS", "Francais"), listOf("FRA", "FRE", "VFF", "VFQ")),
    LanguageTokens("deu", listOf("German", "Deutsch"), listOf("GER", "DEU")),
    LanguageTokens("spa", listOf("Spanish", "Español", "ESPAÑOL", "Espanol", "Castellano", "Latino"), listOf("SPA", "ESP")),
    LanguageTokens("ita", listOf("Italian", "Italiano"), listOf("ITA")),
    LanguageTokens("rus", listOf("Russian"), listOf("RUS")),
    LanguageTokens("jpn", listOf("Japanese"), listOf("JPN", "JAP")),
    LanguageTokens("kor", listOf("Korean"), listOf("KOR")),
    LanguageTokens("hin", listOf("Hindi"), listOf("HIN")),
    LanguageTokens("por", listOf("Portuguese", "Português", "Portugues"), listOf("POR")),
    LanguageTokens("ara", listOf("Arabic"), listOf("ARA")),
    LanguageTokens("zho", listOf("Chinese", "Mandarin", "Cantonese"), listOf("CHI", "ZHO", "CHS", "CHT")),
    LanguageTokens("nld", listOf("Dutch"), listOf("NLD", "DUT")),
    LanguageTokens("pol", listOf("Polish"), listOf("POL")),
    LanguageTokens("mul", listOf("Multi", "Dual")),
    // A bare "TR" only counts next to a dub/sub marker ("TR Dublaj", "TRSub"), never on its own.
    LanguageTokens("tur", emptyList(), listOf("TR")),
)

private val releaseLanguageRegex: Regex by lazy {
    val tokens = languageTokens.flatMap { it.words + it.codes }.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }
    Regex("(?i)(?<![\\p{L}\\p{N}])($tokens)(?:[ ._-]*(dub(?:bed)?|dublaj|audio|ses|sub(?:s|bed|titles?)?|altyaz[ıi](?:l[ıi])?|srt))?(?![\\p{L}\\p{N}])")
}

private val languageByCode: Map<String, String> by lazy { languageTokens.flatMap { lang -> lang.codes.map { it to lang.code } }.toMap() }
private val languageByWord: Map<String, String> by lazy {
    languageTokens.flatMap { lang -> lang.words.map { it.lowercase() to lang.code } }.toMap()
}
private val bareTurkishDub = Regex("(?i)(?<![\\p{L}])dublaj(?![\\p{L}])")
private val bareTurkishSubtitles = Regex("(?i)(?<![\\p{L}])altyaz[ıi](?:l[ıi])?(?![\\p{L}])")

/**
 * Guesses audio and subtitle languages from release-name tokens ("TR Dublaj", "English French German",
 * "MULTi", a Cyrillic title). Returns ISO 639-2 codes in order of appearance; an English WEB-DL
 * without an explicit language token yields nothing rather than an assumption.
 */
fun inferLanguagesFromTitle(name: String, title: String?): Pair<List<String>, List<String>> {
    val text = listOfNotNull(name, title).joinToString(" ")
    val audio = LinkedHashSet<String>()
    val subtitles = LinkedHashSet<String>()
    val leftovers = StringBuilder(text)
    for (match in releaseLanguageRegex.findAll(text)) {
        val token = match.groupValues[1]
        val marker = match.groupValues[2].lowercase()
        val code = languageByCode[token.uppercase()]?.takeIf { token == token.uppercase() }
            ?: languageByWord[token.lowercase()] ?: continue
        if (token.uppercase() == "TR" && marker.isEmpty()) continue
        val isSubtitle = marker.startsWith("sub") || marker.startsWith("altyaz") || marker == "srt"
        if (isSubtitle) subtitles += code else audio += code
        for (index in match.range) leftovers.setCharAt(index, ' ')
    }
    val rest = leftovers.toString()
    // Turkish trackers often write the bare marker: "Dublaj" is a Turkish dub, "Altyazılı" Turkish subtitles.
    if (bareTurkishDub.containsMatchIn(rest)) audio += "tur"
    if (bareTurkishSubtitles.containsMatchIn(rest)) subtitles += "tur"
    if (text.any { it in 'Ѐ'..'ӿ' }) audio += "rus"
    return audio.toList() to subtitles.toList()
}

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
