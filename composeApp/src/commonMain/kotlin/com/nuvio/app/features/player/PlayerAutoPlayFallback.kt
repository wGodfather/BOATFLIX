package com.nuvio.app.features.player

import com.nuvio.app.features.debrid.DirectDebridPlaybackResolver
import com.nuvio.app.features.p2p.P2pSettingsRepository
import com.nuvio.app.features.streams.StreamItem

/** How many further sources are tried on their own when the source auto-play started fails before it plays. */
internal const val AUTO_PLAY_FALLBACK_MAX_ATTEMPTS = 2

/** One failure can report twice (the torrent engine's state and the failed start): the switch waits for both. */
internal const val AUTO_PLAY_FALLBACK_SETTLE_MS = 400L

/**
 * The sources auto-play may still try, best first, after the one it started. The plan is armed for [sourceUrl]
 * only: a source the user picked has no plan and never switches on its own.
 */
internal data class AutoPlayFallbackPlan(
    val sourceUrl: String,
    val candidates: List<StreamItem>,
    val attemptsLeft: Int = AUTO_PLAY_FALLBACK_MAX_ATTEMPTS,
)

internal data class AutoPlayFallbackStep(val stream: StreamItem, val plan: AutoPlayFallbackPlan)

/**
 * The source to try after [failedSourceUrl] failed before playing, and the plan armed for it. Null when the plan is
 * for another source, the attempts are used up, or no candidate is left that [sourceUrlOf] can start directly.
 */
internal fun AutoPlayFallbackPlan.nextStep(
    failedSourceUrl: String,
    sourceUrlOf: (StreamItem) -> String?,
): AutoPlayFallbackStep? {
    if (failedSourceUrl != sourceUrl || attemptsLeft <= 0) return null
    for ((index, candidate) in candidates.withIndex()) {
        val candidateUrl = sourceUrlOf(candidate)?.takeIf { it != failedSourceUrl } ?: continue
        return AutoPlayFallbackStep(
            stream = candidate,
            plan = AutoPlayFallbackPlan(candidateUrl, candidates.drop(index + 1), attemptsLeft - 1),
        )
    }
    return null
}

/** Hands the plan from the screen that auto-played a source to the player it opens. */
internal object PlayerAutoPlayFallbackStore {
    private var pending: AutoPlayFallbackPlan? = null

    fun arm(sourceUrl: String, candidates: List<StreamItem>) {
        pending = if (candidates.isEmpty()) null else AutoPlayFallbackPlan(sourceUrl, candidates)
    }

    /** The plan for the source a player starts with. Every player start takes it, so it cannot reach a later one. */
    fun take(sourceUrl: String): AutoPlayFallbackPlan? {
        val plan = pending
        pending = null
        return plan?.takeIf { it.sourceUrl == sourceUrl }
    }
}

/**
 * The URL [switchToSource] makes active for [stream], null when it would not start it directly: a debrid link has to
 * be resolved first, P2P is off (the switch would ask), or the source opens outside the player.
 */
internal fun PlayerScreenRuntime.autoPlayFallbackSourceUrl(stream: StreamItem): String? = when {
    DirectDebridPlaybackResolver.shouldResolveToPlayableStream(stream) -> null
    isP2pStream(stream) -> stream.p2pInfoHash
        ?.takeIf { P2pSettingsRepository.isVisible && P2pSettingsRepository.uiState.value.p2pEnabled }
        ?.let { infoHash -> p2pSentinelUrl(infoHash, stream.p2pFileIdx) }
    stream.shouldOpenExternally -> null
    else -> stream.playableDirectUrl
}
