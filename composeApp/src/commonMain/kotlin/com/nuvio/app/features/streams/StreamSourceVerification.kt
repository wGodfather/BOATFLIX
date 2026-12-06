package com.nuvio.app.features.streams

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

internal fun parseStreamSizeBytes(text: String?): Long? {
    val match = Regex("(?i)([0-9]+(?:[.,][0-9]+)?)\\s*(TiB|GiB|MiB|KiB|TB|GB|MB|KB|B)\\b")
        .find(text.orEmpty()) ?: return null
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

internal fun StreamItem.displaySizeBytes(): Long =
    verifiedMedia?.sizeBytes?.takeIf { it > 0 }
        ?: behaviorHints.videoSize?.takeIf { it > 0 }
        ?: clientResolve?.stream?.raw?.size?.takeIf { it > 0 }
        ?: debridCacheStatus?.cachedSize?.takeIf { it > 0 }
        ?: parseStreamSizeBytes(streamSubtitle)
        ?: parseStreamSizeBytes(streamLabel)
        ?: 0L

internal fun StreamItem.displayResolution(): Int {
    verifiedMedia?.let { return it.width } // Width handles cinematic aspect ratios without mislabelling 4K.
    val text = listOfNotNull(clientResolve?.stream?.raw?.parsed?.resolution, behaviorHints.filename, name, title, description).joinToString(" ")
    return when {
        Regex("(?i)\\b(4320p?|8k)\\b").containsMatchIn(text) -> 7680
        Regex("(?i)\\b(2160p?|4k|uhd)\\b").containsMatchIn(text) -> 3840
        Regex("(?i)\\b(1440p?|qhd)\\b").containsMatchIn(text) -> 2560
        Regex("(?i)\\b(1080p?|fhd)\\b").containsMatchIn(text) -> 1920
        Regex("(?i)\\b(720p?|hd)\\b").containsMatchIn(text) -> 1280
        Regex("(?i)\\b(576p?)\\b").containsMatchIn(text) -> 1024
        Regex("(?i)\\b(480p?|sd)\\b").containsMatchIn(text) -> 854
        else -> 0
    }
}

internal fun StreamItem.displayQualityRank(): Int {
    val text = listOfNotNull(behaviorHints.filename, name, title, description, clientResolve?.stream?.raw?.parsed?.quality).joinToString(" ").lowercase()
    return when {
        "remux" in text -> 6
        Regex("blu[ ._-]?ray|bdrip|brrip").containsMatchIn(text) -> 5
        Regex("web[ ._-]?dl").containsMatchIn(text) -> 4
        Regex("web[ ._-]?rip").containsMatchIn(text) -> 3
        "hdtv" in text || "hdrip" in text -> 2
        "dvdrip" in text -> 1
        else -> 0
    }
}

internal fun List<StreamItem>.sortedBySizeAndQuality(): List<StreamItem> =
    sortedWith(compareByDescending<StreamItem> { it.displaySizeBytes() }
        .thenByDescending { it.displayResolution() }
        .thenByDescending { it.displayQualityRank() })

/**
 * Requires an actual filename/title match, not a shared year or a provider's query ID.
 * A movie's release year is read outside the matched title ("Blade Runner 2049" is a title, not a year).
 * A name without a year is decided on the title; a different year (a remake) is rejected, with +/-1 for
 * regional release dates. [exactYear] keeps the stricter rule (stated, identical year) for unverified rows.
 * Diacritics and Cyrillic ё are folded on both sides ("Pan.Prstenu" is "Pán prstenů", "Темный" is "Тёмный").
 */
internal fun matchesVerifiedContent(filename: String, context: StreamVerificationContext, exactYear: Boolean = false): Boolean {
    fun normalized(value: String): String = value.lowercase()
        .map { letter -> plainLetters.getOrNull(accentedLetters.indexOf(letter)) ?: letter }.joinToString("")
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
    val name = normalized(filename.substringAfterLast('/').substringAfterLast('\\'))
    val primary = context.titles.map(::normalized).filter { it.isNotBlank() }
    // TMDB lists many titles per film, some generic ("Up", "1917", "Love"). An alternative title needs four
    // letters; a one-word one must open the name and, for a movie, come with the exact release year.
    val alternative = context.alternativeTitles.map(::normalized).filter { title -> title.count { it.isLetter() } >= 4 && title !in primary }
    val titleMatches = (primary + alternative).distinct().mapNotNull { title ->
        val match = (if (title in name) Regex("(^| )${Regex.escape(title)}( |$)").find(name) else null) ?: return@mapNotNull null
        val oneWordAlternative = title !in primary && ' ' !in title
        if (oneWordAlternative && match.range.first != 0) null else match to oneWordAlternative
    }
    if (titleMatches.isEmpty()) return false
    if (context.type == "movie") {
        val year = context.year
        if (titleMatches.none { (match, oneWordAlternative) ->
                val statedYear = Regex("\\b(?:19|20)[0-9]{2}\\b").find(name.replaceRange(match.range, " "))?.value?.toIntOrNull()
                when {
                    year == null -> !oneWordAlternative
                    exactYear || oneWordAlternative -> statedYear == year
                    else -> statedYear == null || statedYear in year - 1..year + 1
                }
            }) return false
        if (Regex("\\b(?:s[0-9]{1,2}e[0-9]{1,3}|complete series|season|collection|sample|trailer)\\b").containsMatchIn(name)) return false
    } else if (context.season != null && context.episode != null) {
        // Letters/digits delimit the token, not \b: "_" is a word character ("moci_S03E01_Marnûkh").
        val ep = Regex("(?i)(?<![\\p{L}\\p{N}])s([0-9]{1,2})[ ._-]*e([0-9]{1,3})(?![\\p{L}\\p{N}])").find(filename)
            ?: Regex("(?i)(?<![\\p{L}\\p{N}])([0-9]{1,2})x([0-9]{1,3})(?![\\p{L}\\p{N}])").find(filename) ?: return false
        if (ep.groupValues[1].toInt() != context.season || ep.groupValues[2].toInt() != context.episode) return false
    }
    return true
}

// Same position in both strings: each accented lower-case letter and its plain form.
private const val accentedLetters = "áàâäãåāăąćčçďđéèêëěēęėğíìîïīįıłľĺńňñóòôöõøőōřŕśšşșťţțúùûüůűūýÿźžżё"
private const val plainLetters = "aaaaaaaaacccddeeeeeeeegiiiiiiilllnnnoooooooorrsssstttuuuuuuuyyzzzе"
