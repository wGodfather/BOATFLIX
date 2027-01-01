package com.nuvio.app.features.streams

import com.nuvio.app.features.player.AudioLanguageOption
import com.nuvio.app.features.player.DeviceLanguagePreferences
import com.nuvio.app.features.player.PlayerSettingsUiState
import com.nuvio.app.features.settings.ThemeSettingsRepository
import kotlinx.coroutines.flow.StateFlow

/** What the source order needs besides the sources themselves. Without it, sources rank on their own metadata. */
data class StreamRanking(
    /** Runtime of the requested title; turns a file size into an estimated bitrate. */
    val runtimeMinutes: Int? = null,
    /** ISO 639-2 code (`tur`) of the audio/subtitle language to favour; null when none is known. */
    val preferredLanguage: String? = null,
    /** This device's video decoders, read when sorting since the answer may come after the request; null: not considered. */
    val deviceDecoders: StateFlow<List<DeclaredVideoDecoder>?>? = null,
    /** The release group ([StreamBehaviorHints.bingeGroup]) this show was last watched in; null when none is known. */
    val lastReleaseGroup: String? = null,
)

/** Everything the source order compares, computed once per source. Higher is better in every field. */
internal data class StreamRankKey(
    /** False for a cam-type release (CAM, TS, TC, SCR), see [labelQualityRank]. */
    val properRelease: Boolean,
    val torrent: Boolean,
    /** False in the lowest seeder health bucket. */
    val healthy: Boolean,
    val resolutionTier: Int,
    /** True for the release the show was last watched in, see [isSameReleaseAs]. */
    val sameRelease: Boolean,
    val seederHealth: Int,
    val languageMatch: Int,
    /** False when this device is known to have no hardware decoder for the source, see [devicePlayback]. */
    val hardwarePlayback: Boolean,
    /** See [bitrateRank]: not the bitrate itself above [COMFORTABLE_BITRATE_BYTES_PER_SECOND]. */
    val bitrate: Double,
    val seeders: Int,
    val quality: Int,
)

/**
 * Best first: not a cam release, torrent, not poorly seeded, resolution tier, the release the show was last watched
 * in, seeder health bucket, preferred
 * language, played in hardware by this device, estimated bitrate up to the comfortable ceiling, seeders, release
 * quality. A poorly seeded source (the lowest health bucket) is below every healthy one, also one of a lower
 * resolution tier; between healthy sources the resolution tier decides first, and a well-seeded source beats a larger
 * less-seeded one of the same tier. Hardware playback comes before the bitrate because two bitrates are practically
 * never equal: after it, it would never decide.
 */
internal val streamRankOrder: Comparator<StreamRankKey> =
    compareByDescending<StreamRankKey> { it.properRelease }
        .thenByDescending { it.torrent }
        .thenByDescending { it.healthy }
        .thenByDescending { it.resolutionTier }
        .thenByDescending { it.sameRelease }
        .thenByDescending { it.seederHealth }
        .thenByDescending { it.languageMatch }
        .thenByDescending { it.hardwarePlayback }
        .thenByDescending { it.bitrate }
        .thenByDescending { it.seeders }
        .thenByDescending { it.quality }

internal fun StreamItem.rankKey(ranking: StreamRanking): StreamRankKey {
    val seeders = StreamListingPolicy.seedCount(this)
    val seederHealth = seederHealthBucket(seeders)
    val quality = displayQualityRank()
    return StreamRankKey(
        properRelease = quality != CAM_RELEASE_QUALITY_RANK,
        torrent = isTorrentStream,
        // Only a swarm known to be poor sinks: a source that states no seed count is not judged.
        healthy = seeders == null || seederHealth > 0,
        resolutionTier = resolutionTier(displayResolution()),
        sameRelease = isSameReleaseAs(ranking.lastReleaseGroup),
        seederHealth = seederHealth,
        languageMatch = languageMatch(ranking.preferredLanguage),
        hardwarePlayback = devicePlayback(ranking.deviceDecoders?.value) == DevicePlayback.Fine,
        bitrate = bitrateRank(
            bitrate = estimatedBitrate(ranking.runtimeMinutes),
            isBytesPerSecond = (ranking.runtimeMinutes ?: 0) >= MIN_RUNTIME_MINUTES_FOR_BITRATE_CEILING,
        ),
        seeders = seeders ?: 0,
        quality = quality,
    )
}

/**
 * 60 Mbit/s as bytes per second of playback. Measured swarms deliver roughly 4.5 to 10 MB/s, so a file above this
 * (a 2160p remux needs about 9 MB/s) can stall where a lighter one of the same resolution plays through.
 */
internal const val COMFORTABLE_BITRATE_BYTES_PER_SECOND = 7_500_000.0

/**
 * A shorter runtime is not trusted for the ceiling: a catalogue runtime such as "2h 32min" read as 2 minutes would
 * put every source above it. The bitrate itself is still compared, on one scale for all sources.
 */
internal const val MIN_RUNTIME_MINUTES_FOR_BITRATE_CEILING = 5

/**
 * The bitrate as the source order compares it, higher first. Up to the comfortable ceiling the larger bitrate is the
 * better picture. Above it a source ranks below every one that fits, the lighter one first. Without a runtime the
 * value is a file size ([isBytesPerSecond] is false), there is no rate to hold against the ceiling and larger wins.
 */
internal fun bitrateRank(bitrate: Double, isBytesPerSecond: Boolean): Double =
    if (isBytesPerSecond && bitrate > COMFORTABLE_BITRATE_BYTES_PER_SECOND) -bitrate else bitrate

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

/** Whether the provider puts this source in the release group [group], as it does for the episodes of one release. */
internal fun StreamItem.isSameReleaseAs(group: String?): Boolean =
    !group.isNullOrBlank() && behaviorHints.bingeGroup == group

/**
 * 2: the source carries audio in [language], 1: only a subtitle in it, 0: neither, or its languages are unknown.
 * Unknown is never a penalty: it ranks exactly where it did before languages were compared.
 */
internal fun StreamItem.languageMatch(language: String?): Int {
    if (language == null) return 0
    val languages = facts.languages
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
    deviceDecoders = DeviceVideoDecoders.declared,
)
