package com.nuvio.app.features.streams

import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.core.network.isRemoteMediaUrl
import io.ktor.http.decodeURLPart
import kotlinx.serialization.Serializable

// The system runs whatever a link points to, so an addon may only name a web page or a Stremio page.
private val externalLinkSchemes = setOf("http", "https", "stremio")

@Serializable
data class StreamSubtitle(
    val url: String,
    val language: String,
    val name: String? = null,
    val headers: Map<String, String>? = null
)

data class StreamItem(
    val name: String? = null,
    val title: String? = null,
    val description: String? = null,
    val url: String? = null,
    val infoHash: String? = null,
    val fileIdx: Int? = null,
    val externalUrl: String? = null,
    val sources: List<String> = emptyList(),
    val sourceName: String? = null,
    val addonName: String,
    val addonId: String,
    val addonLogo: String? = null,
    val streamType: String? = null,
    val behaviorHints: StreamBehaviorHints = StreamBehaviorHints(),
    val clientResolve: StreamClientResolve? = null,
    val debridCacheStatus: StreamDebridCacheStatus? = null,
    val externalSubtitles: List<StreamSubtitle> = emptyList(),
    val badges: List<StreamBadge> = emptyList(),
    val verifiedMedia: VerifiedStreamMedia? = null,
    val seeders: Int? = null,
    val torrentSourceDetails: TorrentSourceDetails? = null,
) {
    /** Outside the constructor on purpose: not part of equality, and a changed copy reads its labels anew. */
    internal val facts: StreamFacts by lazy(LazyThreadSafetyMode.PUBLICATION) { StreamFacts(this) }

    val streamLabel: String
        get() = name?.takeIf { it.isNotBlank() } ?: "Stream"

    val streamSubtitle: String?
        get() = description

    val verifiedDisplayLabel: String
        get() {
            val media = verifiedMedia ?: return streamLabel
            return if (isTorrentStream) streamLabel else streamLabel.replace(
                Regex("(?i)\\[(?:[48]k|2160p|1440p|1080p|720p|480p)[^\\]]*\\]"), "[${media.width}×${media.height}]",
            )
        }

    val directPlaybackUrl: String?
        get() = url?.trim()?.takeIf { it.isNotEmpty() }

    /**
     * First URL that can be handed directly to a player or HTTP consumer.
     * Only network addresses count: `magnet:`, `torrent://` and local files are filtered out. `externalUrl` is not
     * a media URL in the Stremio SDK contract and must be opened externally.
     */
    val playableDirectUrl: String?
        get() = directPlaybackUrl?.takeIf { it.isRemoteMediaUrl() }

    val externalOpenUrl: String?
        get() = externalUrl
            ?.trim()
            ?.takeIf { it.substringBefore(':').lowercase() in externalLinkSchemes }

    val shouldOpenExternally: Boolean
        get() = url.isNullOrBlank() &&
            infoHash.isNullOrBlank() &&
            clientResolve == null &&
            externalOpenUrl != null

    val torrentMagnetUri: String?
        get() = listOfNotNull(url, externalUrl)
            .firstOrNull { it.isMagnetLink() }

    val torrentSchemeUri: String?
        get() = listOfNotNull(url, externalUrl)
            .firstOrNull { it.isTorrentSchemeUrl() }

    val isDirectDebridStream: Boolean
        get() = clientResolve?.isDirectDebridCandidate == true

    val isInstalledAddonStream: Boolean
        get() = addonId.startsWith("addon:")

    val isTorrentStream: Boolean
        get() = !isDirectDebridStream && (
            !infoHash.isNullOrBlank() ||
            url.isMagnetLink() ||
            externalUrl.isMagnetLink() ||
            url.isTorrentSchemeUrl() ||
            externalUrl.isTorrentSchemeUrl()
        )

    val isCachedDebridTorrentStream: Boolean
        get() = isTorrentStream && debridCacheStatus?.state == StreamDebridCacheState.CACHED

    val needsLocalDebridResolve: Boolean
        get() = isTorrentStream && playableDirectUrl == null

    val p2pInfoHash: String?
        get() = infoHash.normalizedInfoHash()
            ?: clientResolve?.infoHash.normalizedInfoHash()
            ?: torrentMagnetUri.extractBtihInfoHash()
            ?: torrentSchemeUri.extractTorrentSchemeInfoHash()

    val p2pFileIdx: Int?
        get() = fileIdx ?: torrentSchemeUri.extractTorrentSchemeFileIdx()

    /** `tracker:` sources plus the `tr=` trackers of the source's own magnet, which the verifier already announces to. */
    val p2pTrackers: List<String>
        get() = (sources
            .asSequence()
            .filter { it.startsWith("tracker:") }
            .map { it.removePrefix("tracker:").trim() } +
            torrentMagnetUri.magnetTrackers())
            .filter { it.isNotEmpty() }
            .distinct()
            .toList()

    val isAddonDebridCandidate: Boolean
        get() = isInstalledAddonStream && (needsLocalDebridResolve || isDirectDebridStream)

    val hasPlayableSource: Boolean
        get() = url != null || infoHash != null || externalUrl != null || clientResolve != null
}

data class StreamBadge(
    val name: String,
    val imageURL: String = "",
    val tagColor: String = "",
    val tagStyle: String = "",
    val textColor: String = "",
    val borderColor: String = "",
)

fun normalizeStreamType(raw: String?): String? =
    raw?.trim()?.lowercase()?.takeIf { it.isNotBlank() }

private fun String?.isMagnetLink(): Boolean =
    this?.trimStart()?.startsWith("magnet:", ignoreCase = true) == true

private fun String?.isTorrentSchemeUrl(): Boolean =
    this?.trimStart()?.startsWith("torrent://", ignoreCase = true) == true

private fun String?.extractTorrentSchemeInfoHash(): String? {
    val raw = this?.trimStart()?.takeIf { it.isTorrentSchemeUrl() } ?: return null
    return raw.removeRange(0, "torrent://".length)
        .substringBefore('/')
        .substringBefore('?')
        .trim()
        .takeIf { it.isValidInfoHash() }
}

private fun String?.extractTorrentSchemeFileIdx(): Int? {
    val raw = this?.trimStart()?.takeIf { it.isTorrentSchemeUrl() } ?: return null
    val path = raw.removeRange(0, "torrent://".length).substringBefore('?')
    if ('/' !in path) return null
    return path.substringAfter('/')
        .trim()
        .takeIf { segment -> segment.isNotEmpty() && segment.all { it.isDigit() } }
        ?.toIntOrNull()
}

private fun String.isValidInfoHash(): Boolean =
    (length == 40 && all { it in '0'..'9' || it.lowercaseChar() in 'a'..'f' }) ||
        (length == 32 && all { it in '2'..'7' || it.lowercaseChar() in 'a'..'z' })

private fun String?.normalizedInfoHash(): String? =
    this
        ?.trim()
        ?.takeIf { it.isNotEmpty() }

private fun String?.extractBtihInfoHash(): String? {
    val raw = this?.trim()?.takeIf { it.startsWith("magnet:", ignoreCase = true) } ?: return null
    val marker = "btih:"
    val markerIndex = raw.indexOf(marker, ignoreCase = true)
    if (markerIndex < 0) return null
    val start = markerIndex + marker.length
    val end = raw.indexOf('&', start).takeIf { it >= 0 } ?: raw.length
    return raw.substring(start, end)
        .trim()
        .takeIf { it.isNotEmpty() }
}

/**
 * The `tr` values of a magnet. Only those parameters are decoded, one at a time; a value with an invalid
 * escape is skipped, so a malformed `dn` (e.g. `100% Wolf`) can never throw. `+` is kept literally:
 * tracker URLs contain no spaces and magnet generators often leave `+` unencoded.
 */
private fun String?.magnetTrackers(): Sequence<String> {
    val raw = this?.trim()?.takeIf { it.startsWith("magnet:", ignoreCase = true) } ?: return emptySequence()
    return raw.substringAfter('?', "").split('&').asSequence()
        .filter { '=' in it && it.substringBefore('=').equals("tr", ignoreCase = true) }
        .mapNotNull { runCatching { it.substringAfter('=').decodeURLPart() }.getOrNull()?.trim() }
}

fun StreamItem.isSelectableForPlayback(debridEnabled: Boolean): Boolean =
    playableDirectUrl != null ||
        shouldOpenExternally ||
        (AppFeaturePolicy.p2pEnabled && needsLocalDebridResolve && p2pInfoHash != null) ||
        (debridEnabled && isAddonDebridCandidate)

data class StreamBehaviorHints(
    val bingeGroup: String? = null,
    val notWebReady: Boolean = false,
    val videoHash: String? = null,
    val videoSize: Long? = null,
    val filename: String? = null,
    val proxyHeaders: StreamProxyHeaders? = null,
)

data class StreamProxyHeaders(
    val request: Map<String, String>? = null,
    val response: Map<String, String>? = null,
)

enum class StreamDebridCacheState {
    CHECKING,
    CACHED,
    NOT_CACHED,
    UNKNOWN,
}

data class StreamDebridCacheStatus(
    val providerId: String,
    val providerName: String,
    val state: StreamDebridCacheState,
    val cachedName: String? = null,
    val cachedSize: Long? = null,
)

data class StreamClientResolve(
    val type: String? = null,
    val infoHash: String? = null,
    val fileIdx: Int? = null,
    val magnetUri: String? = null,
    val sources: List<String> = emptyList(),
    val torrentName: String? = null,
    val filename: String? = null,
    val mediaType: String? = null,
    val mediaId: String? = null,
    val mediaOnlyId: String? = null,
    val title: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val service: String? = null,
    val serviceIndex: Int? = null,
    val serviceExtension: String? = null,
    val isCached: Boolean? = null,
    val stream: StreamClientResolveStream? = null,
) {
    val isDirectDebridCandidate: Boolean
        get() = type.equals("debrid", ignoreCase = true) &&
            !service.isNullOrBlank() &&
            isCached == true
}

data class StreamClientResolveStream(
    val raw: StreamClientResolveRaw? = null,
)

data class StreamClientResolveRaw(
    val torrentName: String? = null,
    val filename: String? = null,
    val size: Long? = null,
    val folderSize: Long? = null,
    val tracker: String? = null,
    val indexer: String? = null,
    val network: String? = null,
    val parsed: StreamClientResolveParsed? = null,
)

data class StreamClientResolveParsed(
    val rawTitle: String? = null,
    val parsedTitle: String? = null,
    val year: Int? = null,
    val resolution: String? = null,
    val seasons: List<Int> = emptyList(),
    val episodes: List<Int> = emptyList(),
    val quality: String? = null,
    val hdr: List<String> = emptyList(),
    val codec: String? = null,
    val audio: List<String> = emptyList(),
    val channels: List<String> = emptyList(),
    val languages: List<String> = emptyList(),
    val group: String? = null,
    val network: String? = null,
    val edition: String? = null,
    val duration: Long? = null,
    val bitDepth: String? = null,
    val extended: Boolean? = null,
    val theatrical: Boolean? = null,
    val remastered: Boolean? = null,
    val unrated: Boolean? = null,
)

data class AddonStreamGroup(
    val addonName: String,
    val addonId: String,
    val streams: List<StreamItem>,
    val isLoading: Boolean = false,
    val error: String? = null,
)

enum class StreamsEmptyStateReason {
    NoAddonsInstalled,
    NoCompatibleAddons,
    NoStreamsFound,
    StreamFetchFailed,
    /** Providers returned sources, but the listing policy removed every one of them. */
    AllStreamsFiltered,
}

/** "Show anyway" for sources hidden by the quality thresholds; per request, never persisted. */
enum class QualityFilterReveal {
    Hidden,
    Revealing,
    Revealed,
}

data class StreamsUiState(
    val requestToken: String? = null,
    val autoPlayDecided: Boolean = false,
    val groups: List<AddonStreamGroup> = emptyList(),
    val activeAddonIds: Set<String> = emptySet(),
    val selectedFilter: String? = null,
    val isAnyLoading: Boolean = false,
    val emptyStateReason: StreamsEmptyStateReason? = null,
    val autoPlayStream: StreamItem? = null,
    val autoPlayCandidates: List<StreamItem> = emptyList(),
    val isDirectAutoPlayFlow: Boolean = false,
    val showDirectAutoPlayOverlay: Boolean = false,
    val overlayMessage: String? = null,
    /** Sources the listing policy removed for this request, with the reason. */
    val filteredStreams: List<FilteredStream> = emptyList(),
    val qualityFilterReveal: QualityFilterReveal = QualityFilterReveal.Hidden,
    /** Quality-threshold sources the user chose to see. Kept out of [groups], so auto-play never picks them. */
    val revealedStreams: List<StreamItem> = emptyList(),
    /** The listing thresholds and source order this request was loaded with; the screen filters and sorts by the same. */
    val listingThresholds: StreamListingThresholds = StreamListingThresholds(),
    val ranking: StreamRanking = StreamRanking(),
    /** Which load wrote this state; a load that was replaced or stopped must not write into it any more. */
    val loadId: Long = 0L,
    /** Providers that were still loading when the viewer chose a source; the request goes on with them, see [resumed]. */
    val interruptedAddonIds: Set<String> = emptySet(),
    /** When every provider had answered; null while loading, and for a request that was stopped. */
    val completedAtMs: Long? = null,
) {
    val filteredGroups: List<AddonStreamGroup>
        get() = if (selectedFilter == null) groups
                else groups.filter { it.addonId == selectedFilter }

    /** [revealedStreams] of the selected provider chip, like [filteredGroups]. */
    val selectedRevealedStreams: List<StreamItem>
        get() = if (selectedFilter == null) revealedStreams
                else revealedStreams.filter { it.addonId == selectedFilter }

    val allStreams: List<StreamItem>
        get() = filteredGroups.flatMap { it.streams }

    val hasAnyStreams: Boolean
        get() = groups.any { it.streams.isNotEmpty() }
}

/** This list when the viewer chooses a source: nothing loads any more, and what was still loading is remembered. */
internal fun StreamsUiState.stopped(loadId: Long): StreamsUiState {
    if (!isAnyLoading && groups.none { it.isLoading }) return this
    val stoppedGroups = groups.map { group -> if (group.isLoading) group.copy(isLoading = false) else group }
    return copy(
        groups = stoppedGroups,
        isAnyLoading = false,
        loadId = loadId,
        interruptedAddonIds = groups.filter { it.isLoading }.mapTo(mutableSetOf()) { it.addonId },
        emptyStateReason = if (stoppedGroups.isEmpty()) emptyStateReason
            else stoppedGroups.toEmptyStateReason(anyLoading = false, filteredCount = filteredStreams.size),
    )
}

/** Whether this is the unfinished list of the request [token]: asking for it again must not show it as complete. */
internal fun StreamsUiState.wasInterrupted(token: String): Boolean = interruptedAddonIds.isNotEmpty() && requestToken == token

/**
 * This half-finished list, ready to go on: the providers in [addonIds] load again. The torrents they had listed stay
 * and are recognised when they arrive again; a direct link may be a new one each time, so those are left to come back.
 */
internal fun StreamsUiState.resumed(addonIds: Set<String>): StreamsUiState = copy(
    groups = groups.map { group ->
        if (group.addonId !in addonIds) group
        else group.copy(streams = group.streams.filter { it.p2pInfoHash != null }, isLoading = true, error = null)
    },
    isAnyLoading = groups.any { it.addonId in addonIds },
    emptyStateReason = null,
    interruptedAddonIds = emptySet(),
    completedAtMs = null,
    // They are filtered again when they arrive again.
    filteredStreams = filteredStreams.filterNot { it.stream.addonId in addonIds },
    qualityFilterReveal = QualityFilterReveal.Hidden,
    revealedStreams = emptyList(),
).withoutAutoPlay()

internal fun StreamsUiState.withoutAutoPlay(): StreamsUiState = copy(
    autoPlayDecided = true,
    autoPlayStream = null,
    autoPlayCandidates = emptyList(),
    isDirectAutoPlayFlow = false,
    showDirectAutoPlayOverlay = false,
    overlayMessage = null,
)

/** Tells a source that arrives a second time, after [resumed], from a new one. */
internal fun StreamItem.listingIdentity(): String =
    listOf(p2pInfoHash?.lowercase() ?: directPlaybackUrl ?: externalUrl ?: streamLabel, p2pFileIdx, clientResolve?.service).joinToString("|")

/** The sources auto-play may choose from: the normally listed ones only, never [StreamsUiState.revealedStreams]. */
internal fun StreamsUiState.autoPlayStreams(): List<StreamItem> = groups.flatMap { it.streams }
