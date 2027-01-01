package com.nuvio.app.features.streams

import com.nuvio.app.features.debrid.DebridStreamPresentation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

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

/**
 * The thresholds for one request. The size threshold is set with films in mind; an episode is a fraction of a film
 * (a normal 1080p episode is a few hundred megabytes), so an episode request uses a quarter of it.
 */
internal fun StreamListingThresholds.forRequest(isEpisode: Boolean = false): StreamListingThresholds =
    if (isEpisode) copy(minimumBytes = minimumBytes / EPISODE_SIZE_THRESHOLD_DIVISOR) else this

internal const val EPISODE_SIZE_THRESHOLD_DIVISOR = 4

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

    fun seedCount(stream: StreamItem): Int? = stream.facts.seedCount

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

internal fun StreamItem.statedSeedCount(): Int? {
    seeders?.let { return it.takeIf { count -> count >= 0 } }
    // These providers use the Torrentio seed label. Never interpret arbitrary peer/viewer counts.
    val provider = "$addonName ${sourceName.orEmpty()}".lowercase().replace(".", "")
    if (listOf("boat", "torrentio", "torrentsdb").none { it in provider }) return null
    return seedLabel.find(listOfNotNull(name, title, description).joinToString(" "))
        ?.groupValues?.get(1)?.toIntOrNull()
}

private val seedLabel = Regex("👤\\s*([0-9]+)")

/** Why the listing policy kept a provider source off the list. */
enum class StreamFilterReason {
    TooFewSeeders,
    BelowFullHd,
    TooSmall,
    NotTorrent,
    FailedVerification,
    /** A torrent the linked debrid service does not have ready. */
    NotCached;

    /** The quality thresholds; "Show anyway" may override them, see [FilteredStream.isRevealable]. */
    val isQualityThreshold: Boolean
        get() = this == TooFewSeeders || this == BelowFullHd || this == TooSmall
}

/** Why verification refused a source, as far as "Show anyway" needs to tell the refusals apart. */
enum class StreamVerificationFailure {
    /** The torrent's file list or its video data did not arrive in time: nothing was found wrong with it. */
    TimeLimit,
    /** No file name in the torrent could be matched to the requested title and episode. */
    FileNameMismatch,
    /** Anything measured as wrong (duration, container title) or not classified. */
    Other;

    /** The verifier could not confirm the source, which is not the same as having found it wrong. */
    val isUnconfirmed: Boolean
        get() = this == TimeLimit || this == FileNameMismatch
}

/**
 * Carries the reason of a refusal from the verifier back to the listing, without widening every verify signature:
 * the listing puts one note into the coroutine that verifies a source, the verifier writes the first failure into it.
 */
internal class StreamVerificationFailureNote : AbstractCoroutineContextElement(StreamVerificationFailureNote) {
    companion object Key : CoroutineContext.Key<StreamVerificationFailureNote>

    var failure: StreamVerificationFailure? = null
}

/**
 * A source the listing policy removed. [needsVerification]: it was skipped before verification ran.
 * [verificationFailure]: why verification refused it, when the verifier said so.
 */
data class FilteredStream(
    val stream: StreamItem,
    val reason: StreamFilterReason,
    val needsVerification: Boolean,
    val verificationFailure: StreamVerificationFailure? = null,
) {
    /**
     * "Show anyway" may list it: a quality threshold removed it, it is a torrent the verifier could not confirm
     * (time limit, file names it could not read), or one the debrid service does not have ready, which can still be
     * played over the torrent network. A non-torrent source and one measured as wrong stay hidden.
     */
    val isRevealable: Boolean
        get() = reason.isQualityThreshold || reason == StreamFilterReason.NotCached ||
            (reason == StreamFilterReason.FailedVerification &&
            stream.isTorrentStream && verificationFailure?.isUnconfirmed == true)
}

internal fun List<FilteredStream>.countsByReason(): Map<StreamFilterReason, Int> =
    groupingBy { it.reason }.eachCount()

/** The sources of [this] addon group that the debrid presentation is about to remove, so the screen can account for them. */
internal fun AddonStreamGroup.uncachedDebridStreams(): List<FilteredStream> = with(DebridStreamPresentation) {
    streams.filter { it.isUncachedDebridStream }
        .map { FilteredStream(it, StreamFilterReason.NotCached, needsVerification = false) }
}

/** How many sources "Show anyway" can list, see [FilteredStream.isRevealable]. */
internal fun List<FilteredStream>.qualityThresholdCount(): Int =
    count { it.isRevealable }

/**
 * "Show anyway" for the current request: the [FilteredStream.isRevealable] sources. A source that was skipped
 * before verification is verified now, like a normal one. A torrent the verifier could not confirm (then or now) is
 * listed as the provider described it; one it measured as wrong stays hidden.
 */
internal suspend fun revealQualityFilteredStreams(
    filtered: List<FilteredStream>,
    verify: suspend (StreamItem) -> StreamItem?,
    reveal: (StreamItem) -> Unit,
) = coroutineScope {
    filtered.filter { it.isRevealable }.forEach { hidden ->
        val note = StreamVerificationFailureNote()
        launch(note) {
            val shown = if (!hidden.needsVerification) hidden.stream else verify(hidden.stream)
                ?: hidden.stream.takeIf { it.isTorrentStream && note.failure?.isUnconfirmed == true }
            shown?.let(reveal)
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
        val note = StreamVerificationFailureNote()
        launch(note) {
            val verified = verify(stream)
            if (verified == null) {
                onFiltered(FilteredStream(stream, StreamFilterReason.FailedVerification, needsVerification = false,
                    verificationFailure = note.failure))
            } else {
                val reason = StreamListingPolicy.rejectionAfterVerification(verified, thresholds)
                if (reason == null) publish(verified) else onFiltered(FilteredStream(verified, reason, needsVerification = false))
            }
        }
    }
}
