package com.nuvio.app.features.streams

import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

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
    fun rejectionBeforeVerification(stream: StreamItem): StreamFilterReason? {
        if (!stream.isTorrentStream) return StreamFilterReason.NotTorrent
        if ((seedCount(stream) ?: -1) < minimumSeeders) return StreamFilterReason.TooFewSeeders
        if (stream.displaySizeBytes() in 1 until minimumTorrentBytes) return StreamFilterReason.TooSmall
        // Unknown dimensions can still be measured by the verifier; known low quality can be skipped.
        val width = stream.displayResolution()
        return if (width == 0 || width >= minimumWidth) null else StreamFilterReason.BelowFullHd
    }

    /** Why a (verified) source is kept off the list; null when it is listed. Unknown size or width do not pass. */
    fun rejectionAfterVerification(stream: StreamItem): StreamFilterReason? = when {
        !stream.isTorrentStream -> StreamFilterReason.NotTorrent
        (seedCount(stream) ?: -1) < minimumSeeders -> StreamFilterReason.TooFewSeeders
        stream.displaySizeBytes() < minimumTorrentBytes -> StreamFilterReason.TooSmall
        stream.displayResolution() < minimumWidth -> StreamFilterReason.BelowFullHd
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

internal fun List<StreamItem>.sortedForSourceListing(): List<StreamItem> =
    sortedWith(compareByDescending<StreamItem> { it.isTorrentStream }
        .thenByDescending { it.displaySizeBytes() }
        .thenByDescending { it.displayResolution() }
        .thenByDescending { it.displayQualityRank() })

/** Publish each ready source immediately, even if another source in the same addon is stalled. */
internal suspend fun publishEligibleStreams(
    streams: List<StreamItem>,
    verify: suspend (StreamItem) -> StreamItem?,
    publish: (StreamItem) -> Unit,
    onFiltered: (FilteredStream) -> Unit = {},
) = coroutineScope {
    streams.filter { stream ->
        val reason = StreamListingPolicy.rejectionBeforeVerification(stream)
        if (reason != null) onFiltered(FilteredStream(stream, reason, needsVerification = true))
        reason == null
    }.sortedByDescending { StreamListingPolicy.seedCount(it) ?: 0 }.forEach { stream ->
        launch {
            val verified = verify(stream)
            if (verified == null) {
                onFiltered(FilteredStream(stream, StreamFilterReason.FailedVerification, needsVerification = false))
            } else {
                val reason = StreamListingPolicy.rejectionAfterVerification(verified)
                if (reason == null) publish(verified) else onFiltered(FilteredStream(verified, reason, needsVerification = false))
            }
        }
    }
}
