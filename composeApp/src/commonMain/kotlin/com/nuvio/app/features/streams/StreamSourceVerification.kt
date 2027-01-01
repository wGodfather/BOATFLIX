package com.nuvio.app.features.streams

import com.nuvio.app.features.p2p.maxCombinedEpisodes
import com.nuvio.app.features.tmdb.TmdbAlternativeTitles

internal data class StreamVerificationContext(
    val type: String,
    val videoId: String,
    val titles: List<String>,
    val year: Int? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val runtimeMinutes: Int? = null,
    /** Original, alternative and translated titles (TMDB); matched under a guard against short or generic ones. */
    val alternativeTitles: List<String> = emptyList(),
    /** The episode's running number over all regular seasons, as anime releases count ("Example Show - 137"). */
    val absoluteEpisode: Int? = null,
)

/** Measured media facts. Provider labels alone do not establish verification. */
data class VerifiedStreamMedia(
    val width: Int,
    val height: Int,
    val codec: String,
    val sizeBytes: Long? = null,
    val durationSeconds: Double? = null,
    val contentTitle: String? = null,
    /** Normalised ISO 639-2 language tags of the probed audio / subtitle streams, in stream order. */
    val audioLanguages: List<String> = emptyList(),
    val subtitleLanguages: List<String> = emptyList(),
)

internal expect object StreamSourceVerifier {
    val enabled: Boolean
    suspend fun prepareContext(context: StreamVerificationContext): StreamVerificationContext
    suspend fun verify(stream: StreamItem, context: StreamVerificationContext): StreamItem?
}

/** List complete provider candidates without downloading torrent pieces just to show a row. */
internal fun StreamItem.hasCompleteTorrentListingMetadata(
    context: StreamVerificationContext,
    thresholds: StreamListingThresholds = StreamListingThresholds(),
): Boolean =
    isTorrentStream && StreamListingPolicy.rejectionBeforeVerification(this, thresholds) == null &&
        StreamListingPolicy.rejectionAfterVerification(this, thresholds) == null &&
        // With a threshold switched off an unknown size or width passes both checks; it is still not complete.
        displaySizeBytes() > 0 && displayResolution() > 0 &&
        listOfNotNull(behaviorHints.filename, title, name).any { matchesVerifiedContent(it, context, exactYear = true) }

internal suspend fun prepareStreamForListing(
    stream: StreamItem,
    context: StreamVerificationContext,
    thresholds: StreamListingThresholds = StreamListingThresholds(),
    verify: suspend (StreamItem, StreamVerificationContext) -> StreamItem? = StreamSourceVerifier::verify,
): StreamItem? {
    // A debrid source has no media URL until it is resolved for playback, so there is nothing to probe yet.
    if (stream.isDirectDebridStream) return stream
    // Other-language titles arrive from TMDB in the background; until then the titles already known decide.
    val current = TmdbAlternativeTitles.cached(context.type, context.videoId).takeIf { it.isNotEmpty() }
        ?.let { context.copy(alternativeTitles = (context.alternativeTitles + it).distinct()) } ?: context
    return if (stream.hasCompleteTorrentListingMetadata(current, thresholds)) stream else verify(stream, current)
}

private val streamSizeLabel = Regex("(?i)([0-9]+(?:[.,][0-9]+)?)\\s*(TiB|GiB|MiB|KiB|TB|GB|MB|KB|B)\\b")

internal fun parseStreamSizeBytes(text: String?): Long? {
    val match = streamSizeLabel.find(text.orEmpty()) ?: return null
    val value = match.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
    val factor = when (match.groupValues[2].uppercase()) {
        "TB", "TIB" -> 1_099_511_627_776.0
        "GB", "GIB" -> 1_073_741_824.0
        "MB", "MIB" -> 1_048_576.0
        "KB", "KIB" -> 1_024.0
        else -> 1.0
    }
    return (value * factor).takeIf { it.isFinite() && it > 0 && it < Long.MAX_VALUE.toDouble() }?.toLong()
}

internal fun StreamItem.displaySizeBytes(): Long = facts.sizeBytes

internal fun StreamItem.statedSizeBytes(): Long =
    verifiedMedia?.sizeBytes?.takeIf { it > 0 }
        ?: behaviorHints.videoSize?.takeIf { it > 0 }
        ?: clientResolve?.stream?.raw?.size?.takeIf { it > 0 }
        ?: debridCacheStatus?.cachedSize?.takeIf { it > 0 }
        ?: parseStreamSizeBytes(streamSubtitle)
        ?: parseStreamSizeBytes(streamLabel)
        ?: 0L

internal fun StreamItem.displayResolution(): Int = facts.resolutionWidth

internal fun StreamItem.statedResolutionWidth(): Int {
    verifiedMedia?.let { return it.width } // Width handles cinematic aspect ratios without mislabelling 4K.
    return labelResolutionWidth(listOfNotNull(clientResolve?.stream?.raw?.parsed?.resolution, behaviorHints.filename, name, title, description).joinToString(" "))
}

/** See [labelQualityRank]: a cam-type release is below an unknown one. */
internal fun StreamItem.displayQualityRank(): Int = facts.qualityRank

internal fun StreamItem.statedQualityRank(): Int =
    labelQualityRank(listOfNotNull(behaviorHints.filename, name, title, description, clientResolve?.stream?.raw?.parsed?.quality).joinToString(" "))

internal fun List<StreamItem>.sortedBySizeAndQuality(): List<StreamItem> =
    sortedWith(compareByDescending<StreamItem> { it.displaySizeBytes() }
        .thenByDescending { it.displayResolution() }
        .thenByDescending { it.displayQualityRank() })

/**
 * Requires an actual filename/title match, not a shared year or a provider's query ID.
 * A movie's release year is read outside the matched title ("Blade Runner 2049" is a title, not a year).
 * A name without a year is decided on the title; a different year (a remake) is rejected, with +/-1 for
 * regional release dates. [exactYear] keeps the stricter rule (stated, identical year) for unverified rows.
 * Diacritics and Cyrillic ё are folded on both sides ("Pan.Prstenu" is "Pán prstenů", "Темный" is "Тёмный"), an
 * apostrophe may be left out or written as a separator ("Schindlers.List", "Schindler.s.List"), and "&" and "and"
 * are the same.
 *
 * [filename] may be a path inside a torrent. Its last segment decides. Only when that segment carries no title at
 * all (season packs: "Example Show S01/S01E03.mkv") may a folder supply the title, and never for an unverified row.
 * The episode is read from the file: "S01E03", "1x03", a combined "S01E03E04" / "S01E03-E04" / "S01E03-04" of at
 * most [maxCombinedEpisodes] episodes (a wider range is a pack or a whole season in one file and matches nothing),
 * or, for a verified path only, a bare number, see [bareEpisodeNumbers].
 */
internal fun matchesVerifiedContent(filename: String, context: StreamVerificationContext, exactYear: Boolean = false): Boolean {
    val segments = filename.replace('\\', '/').split('/')
    val base = segments.last()
    val folders = segments.dropLast(1).asReversed().filter { it.isNotBlank() } // The nearest folder first.
    val baseHits = titleHits(base, context)
    if (context.type == "movie") {
        val year = context.year
        val name = folded(base, dropApostrophes = false)
        if (notTheRequestedMovie.containsMatchIn(name)) return false
        if (baseHits.isNotEmpty()) return baseHits.any { it.yearAgrees(year, exactYear, requireStated = false) }
        // "Example Movie (2015)/video.mkv": the folder must name the title together with the year, and the file
        // may not state another year.
        if (exactYear || year == null) return false
        if (yearToken.findAll(name).any { it.value.toInt() !in year - 1..year + 1 }) return false
        // A folder of several films ("Example Trilogy (1985-1990)/Part II.mkv") says nothing about one file.
        return folders.any { folder ->
            val folderName = folded(folder, dropApostrophes = false)
            !notTheRequestedMovie.containsMatchIn(folderName) && !severalMovies.containsMatchIn(folderName) &&
                yearToken.findAll(folderName).map { it.value }.distinct().count() == 1 &&
                titleHits(folder, context).any { it.yearAgrees(year, exactYear = false, requireStated = true) }
        }
    }
    val season = context.season
    val episode = context.episode
    if (season == null || episode == null) return baseHits.isNotEmpty()
    if (baseHits.isEmpty() && (exactYear || folders.none { titleHits(it, context).isNotEmpty() })) return false
    statedEpisodes(base)?.let { (statedSeason, episodes) -> return statedSeason == season && episode in episodes }
    if (!exactYear && bareEpisodeNumbers(base, baseHits).any { (statedSeason, number) ->
            when (statedSeason ?: folders.firstNotNullOfOrNull(::seasonOf)) {
                // Without a season only the running number counts; in season 1 that is the episode number.
                null -> number == context.absoluteEpisode || (season == 1 && number == episode)
                season -> number == episode || number == context.absoluteEpisode
                else -> false
            }
        }) return true
    // The file states no episode of its own: the folder of a single episode may ("Example.Show.S02E03/video.mkv").
    val folderLabel = folders.firstNotNullOfOrNull(::statedEpisodes) ?: return false
    return folderLabel.first == season && folderLabel.second == setOf(episode)
}

/** How many episodes the file at [path] says it combines ("S01E01E02" is 2); 1 for an ordinary file. */
internal fun combinedEpisodeCount(path: String): Int =
    statedEpisodes(path.replace('\\', '/').substringAfterLast('/'))?.second?.size?.coerceAtLeast(1) ?: 1

/**
 * Whether a probed duration fits the catalogue runtime. An unknown runtime never rejects.
 *
 * A direct source keeps the strict rule: within 20 % of the runtime, and an unknown duration is rejected.
 * A torrent file already matched by name, so an unknown duration is accepted and the range leaves room for
 * extended cuts: 0.7x to 1.5x for a film. For an episode the catalogue only has the show's usual runtime (a
 * "60 min" show runs 42, a finale may run double), so it is 0.5x to 3x, or to 1.5x per episode for a file that
 * combines more than two ([episodesCovered]).
 */
internal fun verifiedDurationMatches(
    durationSeconds: Double?,
    runtimeMinutes: Int?,
    isTorrentFile: Boolean,
    isEpisode: Boolean = false,
    episodesCovered: Int = 1,
): Boolean {
    val expected = runtimeMinutes?.takeIf { it > 0 }?.times(60.0) ?: return true
    if (!isTorrentFile) {
        val seconds = durationSeconds ?: return false
        return seconds >= expected * 0.8 && seconds <= expected * 1.2
    }
    val seconds = durationSeconds?.takeIf { it > 0 } ?: return true
    val shortest = if (isEpisode) 0.5 else 0.7
    val longest = if (isEpisode) 1.5 * maxOf(episodesCovered, 2) else 1.5
    return seconds >= expected * shortest && seconds <= expected * longest
}

/** A title found as whole words in [name], which is the folded text it was found in. */
private class TitleHit(val name: String, val range: IntRange, val oneWordAlternative: Boolean) {
    fun yearAgrees(year: Int?, exactYear: Boolean, requireStated: Boolean): Boolean {
        val statedYear = yearToken.find(name.replaceRange(range, " "))?.value?.toIntOrNull()
        return when {
            year == null -> !oneWordAlternative && !requireStated
            exactYear || oneWordAlternative -> statedYear == year
            statedYear == null -> !requireStated
            else -> statedYear in year - 1..year + 1
        }
    }
}

private fun titleHits(text: String, context: StreamVerificationContext): List<TitleHit> {
    // An apostrophe is either left out ("Schindlers List") or becomes a separator ("Schindler s List").
    val apostrophe = apostrophes.containsMatchIn(text) ||
        context.titles.any { apostrophes.containsMatchIn(it) } || context.alternativeTitles.any { apostrophes.containsMatchIn(it) }
    return (if (apostrophe) listOf(false, true) else listOf(false)).flatMap { dropApostrophes ->
        val name = folded(text, dropApostrophes)
        val primary = context.titles.map { folded(it, dropApostrophes) }.filter { it.isNotBlank() }
        // TMDB lists many titles per film, some generic ("Up", "1917", "Love"). An alternative title needs four
        // letters; a one-word one must open the name and, for a movie, come with the exact release year.
        val alternative = context.alternativeTitles.map { folded(it, dropApostrophes) }
            .filter { title -> title.count { it.isLetter() } >= 4 && title !in primary }
        (primary + alternative).distinct().mapNotNull { title ->
            val match = (if (title in name) Regex("(^| )${Regex.escape(title)}( |$)").find(name) else null) ?: return@mapNotNull null
            val oneWordAlternative = title !in primary && ' ' !in title
            if (oneWordAlternative && match.range.first != 0) null else TitleHit(name, match.range, oneWordAlternative)
        }
    }
}

/** Lower case, plain letters, separators as one space, and without the word "and" ("&" is a separator already). */
private fun folded(value: String, dropApostrophes: Boolean): String {
    val plain = value.lowercase().map { letter -> plainLetters.getOrNull(accentedLetters.indexOf(letter)) ?: letter }.joinToString("")
    return (if (dropApostrophes) plain.replace(apostrophes, "") else plain).replace(nonAlphanumeric, " ").trim()
        .split(' ').filter { it != "and" }.joinToString(" ")
}

/**
 * The season and the episodes a name states with its first episode token, or null without one. A range wider than
 * [maxCombinedEpisodes] gives no episodes: "S01E01-E24" is a whole season, not any one of its episodes.
 */
private fun statedEpisodes(text: String): Pair<Int, Set<Int>>? {
    val token = seasonEpisodeToken.find(text) ?: crossEpisodeToken.find(text) ?: return null
    val season = token.groupValues[1].toInt()
    var previous = token.groupValues[2].toInt()
    val episodes = mutableSetOf(previous)
    for (next in episodeContinuation.findAll(token.groupValues[3])) {
        val number = next.groupValues[2].toInt()
        if (next.groupValues[1].isEmpty()) {
            episodes.add(number)
        } else {
            if (number < previous || number - previous >= maxCombinedEpisodes) return season to emptySet<Int>()
            episodes.addAll(previous..number)
        }
        previous = number
    }
    return season to (if (episodes.size > maxCombinedEpisodes) emptySet<Int>() else episodes)
}

/**
 * Numbers a file name gives without an "SxxEyy" token, each with the season stated next to it (or null). Read only
 * where a mix-up with another show is unlikely:
 *  - right after the title: "[Group] Example Show - 07 [1080p]", "Example Show S2 - 07", "Example.Show.E07". At
 *    least two digits, and nothing between title and number ("Example Show Z - 07" is another show, "Example
 *    Show 2 - 07" a sequel);
 *  - opening the name, when the title is on a folder: "Example Show/Season 1/03 - Pilot.mkv".
 * Whether such a number is the requested episode depends on the season, see [matchesVerifiedContent].
 */
private fun bareEpisodeNumbers(base: String, baseHits: List<TitleHit>): List<Pair<Int?, Int>> =
    if (baseHits.isEmpty()) {
        listOfNotNull(leadingEpisodeNumber.find(base)?.let { null to it.groupValues[1].toInt() })
    } else {
        baseHits.mapNotNull { hit ->
            numberAfterTitle.find(hit.name.substring(hit.range.last + 1).trimStart())
                ?.let { it.groupValues[1].toIntOrNull() to it.groupValues[2].toInt() }
        }
    }

/** The one season a name or folder states ("Season 2", "S02", "Sezon 2", also in "S02E01-E10"). */
private fun seasonOf(segment: String): Int? =
    seasonMarker.findAll(segment).map { it.groupValues[1].toInt() }.distinct().toList().singleOrNull()
        ?: seasonEpisodeToken.find(segment)?.groupValues?.get(1)?.toInt()

private val apostrophes = Regex("['’‘`´ʼ]")
private val nonAlphanumeric = Regex("[^\\p{L}\\p{N}]+")
private val yearToken = Regex("\\b(?:19|20)[0-9]{2}\\b")
private val severalMovies = Regex("\\b(?:trilogy|duology|quadrilogy|tetralogy|pentalogy|saga|anthology|box ?set|pack|movies|films|[2-9] ?film)\\b")
private val notTheRequestedMovie = Regex("\\b(?:s[0-9]{1,2}e[0-9]{1,3}|complete series|season|collection|sample|trailer)\\b")
// Letters/digits delimit the token, not \b: "_" is a word character ("moci_S03E01_Marnûkh"). The third group is
// the rest of a combined file: "E02", "-E02", " - E02", or "-02" (two digits, so "-5.1" is not an episode).
private val seasonEpisodeToken = Regex("(?i)(?<![\\p{L}\\p{N}])s([0-9]{1,2})[ ._-]*e([0-9]{1,3})((?:[ ._]*-?[ ._]*e[0-9]{1,3}|-[0-9]{2,3})*)(?![\\p{L}\\p{N}])")
private val crossEpisodeToken = Regex("(?i)(?<![\\p{L}\\p{N}])([0-9]{1,2})x([0-9]{1,3})((?:-[0-9]{2,3})*)(?![\\p{L}\\p{N}])")
private val episodeContinuation = Regex("(?i)(-?)[ ._]*e?([0-9]{1,3})")
private val seasonMarker = Regex("(?i)(?<![\\p{L}\\p{N}])(?:s|season[ ._-]*|sezon[ ._-]*)([0-9]{1,2})(?![\\p{L}\\p{N}])")
private val leadingEpisodeNumber = Regex("(?i)^(?:e|ep|episode[ ._-]*|bölüm[ ._-]*)?([0-9]{1,3})(?=$|[ ._-])")
// On folded text, directly after the title: an optional year, an optional season, then the number.
private val numberAfterTitle = Regex("^(?:(?:19|20)[0-9]{2} )?(?:(?:s|season |sezon )([0-9]{1,2}) )?(?:(?:episode|ep|e) ?)?([0-9]{2,4})(?:v[0-9])?(?: |$)")

// Same position in both strings: each accented lower-case letter and its plain form.
private const val accentedLetters = "áàâäãåāăąćčçďđéèêëěēęėğíìîïīįıłľĺńňñóòôöõøőōřŕśšşșťţțúùûüůűūýÿźžżё"
private const val plainLetters = "aaaaaaaaacccddeeeeeeeegiiiiiiilllnnnoooooooorrsssstttuuuuuuuyyzzzе"
