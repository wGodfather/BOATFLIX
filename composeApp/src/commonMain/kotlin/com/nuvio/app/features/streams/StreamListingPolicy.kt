package com.nuvio.app.features.streams

import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * The listing thresholds, chosen in settings. The defaults are the values that were fixed before they became
 * settings; 0 switches a threshold off, and then an unknown value passes it too.
 */
data class StreamListingThresholds(
    val minimumWidth: Int = StreamListingPolicy.minimumWidth,
    val minimumBytes: Long = StreamListingPolicy.minimumTorrentBytes,
    val minimumSeeders: Int = StreamListingPolicy.minimumSeeders,
    /** Also list direct/debrid sources. They carry no seed or size metadata, so those thresholds skip them. */
    val showNonTorrent: Boolean = false,
)

/** "1080p" for a minimum width as the settings store it. */
internal fun streamResolutionLabel(width: Int): String = when (width) {
    1280 -> "720p"
    1920 -> "1080p"
    2560 -> "1440p"
    3840 -> "2160p"
    else -> "$width px"
}

/** "500 MB" or "2 GB" for a size in megabytes as the settings store it. */
internal fun streamSizeLabel(megabytes: Int): String =
    if (megabytes % 1024 == 0) "${megabytes / 1024} GB" else "$megabytes MB"

/** A provider's seed count is availability metadata, not a guarantee of playback speed. */
internal object StreamListingPolicy {
    const val minimumSeeders = 5
    const val minimumTorrentBytes = 1_073_741_824L
    const val minimumWidth = 1920

    fun seedCount(stream: StreamItem): Int? {
        stream.seeders?.let { return it.takeIf { count -> count >= 0 } }
        // These providers use the Torrentio seed label. Never interpret arbitrary peer/viewer counts.
        val provider = "${stream.addonName} ${stream.sourceName.orEmpty()}".lowercase().replace(".", "")
        if (listOf("boat", "torrentio", "torrentsdb").none { it in provider }) return null
        return Regex("👤\\s*([0-9]+)").find(listOfNotNull(stream.name, stream.title, stream.description).joinToString(" "))
            ?.groupValues?.get(1)?.toIntOrNull()
    }

    /** Why a source is skipped before the (expensive) verification; null when it may be verified. */
    fun rejectionBeforeVerification(
        stream: StreamItem,
        thresholds: StreamListingThresholds = StreamListingThresholds(),
    ): StreamFilterReason? {
        if (!stream.isTorrentStream) return nonTorrentRejection(stream, thresholds)
        if ((seedCount(stream) ?: 0) < thresholds.minimumSeeders) return StreamFilterReason.TooFewSeeders
        if (stream.displaySizeBytes() in 1 until thresholds.minimumBytes) return StreamFilterReason.TooSmall
        // Unknown dimensions can still be measured by the verifier; known low quality can be skipped.
        val width = stream.displayResolution()
        return if (width == 0 || width >= thresholds.minimumWidth) null else StreamFilterReason.BelowFullHd
    }

    /** Why a (verified) source is kept off the list; null when it is listed. Unknown size or width do not pass. */
    fun rejectionAfterVerification(
        stream: StreamItem,
        thresholds: StreamListingThresholds = StreamListingThresholds(),
    ): StreamFilterReason? = when {
        !stream.isTorrentStream -> nonTorrentRejection(stream, thresholds)
        (seedCount(stream) ?: 0) < thresholds.minimumSeeders -> StreamFilterReason.TooFewSeeders
        stream.displaySizeBytes() < thresholds.minimumBytes -> StreamFilterReason.TooSmall
        stream.displayResolution() < thresholds.minimumWidth -> StreamFilterReason.BelowFullHd
        else -> null
    }

    /** A non-torrent source is listed only on request; then just a known resolution below the minimum hides it. */
    private fun nonTorrentRejection(stream: StreamItem, thresholds: StreamListingThresholds): StreamFilterReason? = when {
        !thresholds.showNonTorrent -> StreamFilterReason.NotTorrent
        stream.displayResolution() in 1 until thresholds.minimumWidth -> StreamFilterReason.BelowFullHd
        else -> null
    }

    fun beforeVerification(stream: StreamItem): Boolean = rejectionBeforeVerification(stream) == null

    fun isVisible(stream: StreamItem): Boolean = rejectionAfterVerification(stream) == null
}

/** Why the listing policy kept a provider source off the list. */
enum class StreamFilterReason {
    TooFewSeeders,
    BelowFullHd,
    TooSmall,
    NotTorrent,
    FailedVerification;

    /** Only these may be overridden by "Show anyway". Non-torrent and wrong-file sources stay hidden. */
    val isQualityThreshold: Boolean
        get() = this == TooFewSeeders || this == BelowFullHd || this == TooSmall
}

/** A source the listing policy removed. [needsVerification]: it was skipped before verification ran. */
data class FilteredStream(
    val stream: StreamItem,
    val reason: StreamFilterReason,
    val needsVerification: Boolean,
)

internal fun List<FilteredStream>.countsByReason(): Map<StreamFilterReason, Int> =
    groupingBy { it.reason }.eachCount()

internal fun List<FilteredStream>.qualityThresholdCount(): Int =
    count { it.reason.isQualityThreshold }

/**
 * "Show anyway" for the current request: only sources removed by a quality threshold. A source that was
 * skipped before verification is verified now, like a normal one; a failed verification stays hidden.
 */
internal suspend fun revealQualityFilteredStreams(
    filtered: List<FilteredStream>,
    verify: suspend (StreamItem) -> StreamItem?,
    reveal: (StreamItem) -> Unit,
) = coroutineScope {
    filtered.filter { it.reason.isQualityThreshold }.forEach { hidden ->
        launch {
            (if (hidden.needsVerification) verify(hidden.stream) else hidden.stream)?.let(reveal)
        }
    }
}

/** Listing and auto-play share one order, see [streamRankOrder]; equally ranked sources keep their order. */
internal fun List<StreamItem>.sortedForSourceListing(ranking: StreamRanking = StreamRanking()): List<StreamItem> =
    map { it to it.rankKey(ranking) }
        .sortedWith { left, right -> streamRankOrder.compare(left.second, right.second) }
        .map { it.first }

/** Publish each ready source immediately, even if another source in the same addon is stalled. */
internal suspend fun publishEligibleStreams(
    streams: List<StreamItem>,
    verify: suspend (StreamItem) -> StreamItem?,
    publish: (StreamItem) -> Unit,
    onFiltered: (FilteredStream) -> Unit = {},
    thresholds: StreamListingThresholds = StreamListingThresholds(),
) = coroutineScope {
    streams.filter { stream ->
        val reason = StreamListingPolicy.rejectionBeforeVerification(stream, thresholds)
        if (reason != null) onFiltered(FilteredStream(stream, reason, needsVerification = true))
        reason == null
    }.sortedByDescending { StreamListingPolicy.seedCount(it) ?: 0 }.forEach { stream ->
        launch {
            val verified = verify(stream)
            if (verified == null) {
                onFiltered(FilteredStream(stream, StreamFilterReason.FailedVerification, needsVerification = false))
            } else {
                val reason = StreamListingPolicy.rejectionAfterVerification(verified, thresholds)
                if (reason == null) publish(verified) else onFiltered(FilteredStream(verified, reason, needsVerification = false))
            }
        }
    }
}
