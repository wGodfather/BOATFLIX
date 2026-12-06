package com.nuvio.app.features.streams

import com.nuvio.app.features.player.AudioLanguageOption
import com.nuvio.app.features.player.DeviceLanguagePreferences
import com.nuvio.app.features.player.PlayerSettingsUiState
import com.nuvio.app.features.settings.ThemeSettingsRepository

/** What the source order needs besides the sources themselves. Without it, sources rank on their own metadata. */
data class StreamRanking(
    /** Runtime of the requested title; turns a file size into an estimated bitrate. */
    val runtimeMinutes: Int? = null,
    /** ISO 639-2 code (`tur`) of the audio/subtitle language to favour; null when none is known. */
    val preferredLanguage: String? = null,
)

/** Everything the source order compares, computed once per source. Higher is better in every field. */
internal data class StreamRankKey(
    val torrent: Boolean,
    val resolutionTier: Int,
    val seederHealth: Int,
    val languageMatch: Int,
    val bitrate: Double,
    val seeders: Int,
    val quality: Int,
)

/**
 * Best first: torrent, resolution tier, seeder health bucket, preferred language, estimated bitrate, seeders,
 * release quality. A well-seeded source beats a larger poorly-seeded one of the same resolution tier.
 */
internal val streamRankOrder: Comparator<StreamRankKey> =
    compareByDescending<StreamRankKey> { it.torrent }
        .thenByDescending { it.resolutionTier }
        .thenByDescending { it.seederHealth }
        .thenByDescending { it.languageMatch }
        .thenByDescending { it.bitrate }
        .thenByDescending { it.seeders }
        .thenByDescending { it.quality }

internal fun StreamItem.rankKey(ranking: StreamRanking): StreamRankKey {
    val seeders = StreamListingPolicy.seedCount(this)
    return StreamRankKey(
        torrent = isTorrentStream,
        resolutionTier = resolutionTier(displayResolution()),
        seederHealth = seederHealthBucket(seeders),
        languageMatch = languageMatch(ranking.preferredLanguage),
        bitrate = estimatedBitrate(ranking.runtimeMinutes),
        seeders = seeders ?: 0,
        quality = displayQualityRank(),
    )
}

/** 0: below 720p or unknown, then 720p, 1080p, 1440p, 2160p and 4320p, on the width [displayResolution] reports. */
internal fun resolutionTier(width: Int): Int = when {
    width >= 7680 -> 5
    width >= 3840 -> 4
    width >= 2560 -> 3
    width >= 1920 -> 2
    width >= 1280 -> 1
    else -> 0
}

/** 0: unknown or fewer than 10 seeders, 1: 10 to 49, 2: 50 or more. */
internal fun seederHealthBucket(seeders: Int?): Int = when {
    seeders == null || seeders < 10 -> 0
    seeders < 50 -> 1
    else -> 2
}

/**
 * Size per second of playback when the title's runtime is known (a measured duration is more exact than the
 * catalogue runtime), otherwise the size itself. One sort never mixes the two: that depends on [runtimeMinutes] only.
 */
internal fun StreamItem.estimatedBitrate(runtimeMinutes: Int?): Double {
    val size = displaySizeBytes().toDouble()
    val runtimeSeconds = runtimeMinutes?.takeIf { it > 0 }?.times(60.0) ?: return size
    return size / (verifiedMedia?.durationSeconds?.takeIf { it > 0 } ?: runtimeSeconds)
}

/**
 * 2: the source carries audio in [language], 1: only a subtitle in it, 0: neither, or its languages are unknown.
 * Unknown is never a penalty: it ranks exactly where it did before languages were compared.
 */
internal fun StreamItem.languageMatch(language: String?): Int {
    if (language == null) return 0
    val languages = sourceLanguages(this, torrentSourceDetails)
    return when {
        languages?.audio.orEmpty().any { normalizeLanguageCode(it) == language } -> 2
        languages?.subtitles.orEmpty().any { normalizeLanguageCode(it) == language } ||
            externalSubtitles.any { normalizeLanguageCode(it.language) == language } -> 1
        else -> 0
    }
}

/**
 * The language sources are favoured for, as an ISO 639-2 code: the player's preferred audio language when it
 * names one, otherwise the app language, otherwise the device language. Null when none of them names a language.
 */
internal fun preferredSourceLanguage(
    preferredAudioLanguage: String?,
    appLanguageCode: String?,
    deviceLanguages: List<String> = emptyList(),
): String? = (listOf(preferredAudioLanguage, appLanguageCode) + deviceLanguages).firstNotNullOfOrNull { candidate ->
    val code = candidate?.trim()?.lowercase()?.substringBefore('-')?.substringBefore('_').orEmpty()
    if (code.isEmpty() || code in notLanguageOptions) null
    else normalizeLanguageCode(code).takeIf { it != "und" && it != "mul" }
}

// "device" is also the code of the app language's "follow the device" choice.
private val notLanguageOptions = setOf(AudioLanguageOption.DEFAULT, AudioLanguageOption.DEVICE, AudioLanguageOption.ORIGINAL)

/**
 * Auto-play skips sources above [maxBytes] (unknown sizes pass). When every candidate is above it the cap is ignored,
 * unless [ignoreCapWhenAllLarger] is off: while sources are still arriving a smaller one may yet turn up.
 */
internal fun List<StreamItem>.withinAutoPlaySizeCap(
    maxBytes: Long?,
    ignoreCapWhenAllLarger: Boolean = true,
): List<StreamItem> {
    if (maxBytes == null || maxBytes <= 0L) return this
    val withinCap = filter { it.displaySizeBytes() <= maxBytes }
    return if (withinCap.isEmpty() && ignoreCapWhenAllLarger) this else withinCap
}

/** The listing thresholds the user chose in settings. */
internal fun PlayerSettingsUiState.streamListingThresholds(): StreamListingThresholds = StreamListingThresholds(
    minimumWidth = streamListingMinWidth,
    minimumBytes = streamListingMinSizeMb * 1_048_576L,
    minimumSeeders = streamListingMinSeeders,
    showNonTorrent = streamShowNonTorrentSources,
)

/** The largest file auto-play may pick, or null when the setting is "Unlimited". */
internal fun PlayerSettingsUiState.streamAutoPlayMaxBytes(): Long? =
    streamAutoPlayMaxSizeGb.takeIf { it > 0 }?.let { it * 1_073_741_824L }

/** The source order for these settings: preferred audio language, else the app language, else the device language. */
internal fun PlayerSettingsUiState.streamRanking(runtimeMinutes: Int? = null): StreamRanking = StreamRanking(
    runtimeMinutes = runtimeMinutes,
    preferredLanguage = preferredSourceLanguage(
        preferredAudioLanguage = preferredAudioLanguage,
        appLanguageCode = ThemeSettingsRepository.selectedAppLanguage.value.code,
        deviceLanguages = DeviceLanguagePreferences.preferredLanguageCodes(),
    ),
)
