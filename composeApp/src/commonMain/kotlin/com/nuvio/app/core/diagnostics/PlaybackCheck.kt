package com.nuvio.app.core.diagnostics

import com.nuvio.app.features.addons.httpRequestRaw
import kotlin.time.TimeSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

/**
 * "Why does nothing play here?" answered on the viewer's own device: is the torrent engine able to start,
 * is the internet there, does the torrent network answer, is there room on the disk. Nothing is played or
 * downloaded, and only addresses the app contacts anyway are asked.
 */
internal enum class PlaybackCheckItem { Engine, Internet, TorrentNetwork, Storage }

internal enum class PlaybackCheckStatus { Ok, Warning, Failed }

/** [detail] is the technical reason or measurement, shown small under the explanation. */
internal data class PlaybackCheckResult(
    val item: PlaybackCheckItem,
    val status: PlaybackCheckStatus,
    val detail: String? = null,
)

/** The parts only the platform can do. */
internal interface PlaybackCheckProbe {
    /** Starts the torrent engine and returns its description, or throws the reason it cannot start. Null: not checked here. */
    suspend fun startEngine(): String?

    /** How many of the app's own UDP trackers answered, out of how many were asked. */
    suspend fun reachableTrackers(): Pair<Int, Int>

    /** Free bytes where torrent data is written; negative when unknown. */
    suspend fun freeStorageBytes(): Long
}

/** The desktop and Android apps install a probe at start-up; elsewhere the settings row stays hidden. */
internal object PlaybackCheck {
    var probe: PlaybackCheckProbe? = null
        private set

    fun install(probe: PlaybackCheckProbe) {
        this.probe = probe
    }
}

/** Below this the engine has too little room for even a small film. */
internal const val PLAYBACK_CHECK_LOW_STORAGE_BYTES = 5L * 1024 * 1024 * 1024

private const val CHECK_TIMEOUT_MS = 25_000L

/** The engine waits for DNS and address lookups before it answers; on a network that swallows them that took 45 s. */
private const val ENGINE_CHECK_TIMEOUT_MS = 80_000L

/** An engine that needs this long is held up by the network: every film then starts late. */
internal const val PLAYBACK_CHECK_SLOW_ENGINE_MS = 10_000L
private const val INTERNET_CHECK_URL = "https://api.themoviedb.org/3/configuration"

internal suspend fun runPlaybackCheck(
    probe: PlaybackCheckProbe,
    internetStatus: suspend () -> Int = {
        httpRequestRaw(method = "GET", url = INTERNET_CHECK_URL, headers = emptyMap(), body = "").status
    },
    onResult: (PlaybackCheckResult) -> Unit,
) {
    for (item in PlaybackCheckItem.entries) {
        val result = try {
            withTimeout(if (item == PlaybackCheckItem.Engine) ENGINE_CHECK_TIMEOUT_MS else CHECK_TIMEOUT_MS) {
                when (item) {
                    PlaybackCheckItem.Engine -> {
                        val started = TimeSource.Monotonic.markNow()
                        probe.startEngine()?.let { engineResult(it, started.elapsedNow().inWholeMilliseconds) }
                    }
                    // Any answer proves the connection; without a key this address answers 401.
                    PlaybackCheckItem.Internet -> PlaybackCheckResult(item, PlaybackCheckStatus.Ok, "HTTP ${internetStatus()}")
                    PlaybackCheckItem.TorrentNetwork -> torrentNetworkResult(probe.reachableTrackers())
                    PlaybackCheckItem.Storage -> storageResult(probe.freeStorageBytes())
                }
            }
        } catch (error: Throwable) {
            if (error is CancellationException && error !is kotlinx.coroutines.TimeoutCancellationException) throw error
            PlaybackCheckResult(item, PlaybackCheckStatus.Failed, error.message ?: error::class.simpleName)
        }
        result?.let(onResult)
    }
}

internal fun engineResult(description: String, startMs: Long): PlaybackCheckResult = PlaybackCheckResult(
    item = PlaybackCheckItem.Engine,
    status = if (startMs >= PLAYBACK_CHECK_SLOW_ENGINE_MS) PlaybackCheckStatus.Warning else PlaybackCheckStatus.Ok,
    detail = "$description, ${startMs / 1000}.${startMs % 1000 / 100} s",
)

internal fun torrentNetworkResult(answers: Pair<Int, Int>): PlaybackCheckResult {
    val (answered, asked) = answers
    return PlaybackCheckResult(
        item = PlaybackCheckItem.TorrentNetwork,
        // One tracker being down is ordinary; all of them silent points at the line.
        status = if (answered > 0) PlaybackCheckStatus.Ok else PlaybackCheckStatus.Failed,
        detail = "UDP $answered/$asked",
    )
}

internal fun storageResult(freeBytes: Long): PlaybackCheckResult? {
    if (freeBytes < 0L) return null
    return PlaybackCheckResult(
        item = PlaybackCheckItem.Storage,
        status = if (freeBytes < PLAYBACK_CHECK_LOW_STORAGE_BYTES) PlaybackCheckStatus.Warning else PlaybackCheckStatus.Ok,
        detail = com.nuvio.app.features.updater.formatFileSize(freeBytes),
    )
}

private const val TRACKERS_TIMEOUT_MS = 12_000L

/**
 * Asks every UDP tracker at once and counts the answers; no torrent is named. A name lookup cannot be interrupted,
 * and a network that swallows lookups holds it for long: what has not answered by the limit counts as silent.
 */
internal suspend fun countReachableTrackers(
    trackers: List<String>,
    /** The questions block their thread for seconds, so not the few Default threads. */
    dispatcher: CoroutineDispatcher,
    answers: (String) -> Boolean,
): Pair<Int, Int> {
    val questions = CoroutineScope(SupervisorJob() + dispatcher)
    val asked = trackers.filter { it.startsWith("udp://") }
        .map { tracker -> questions.async { runCatching { answers(tracker) }.getOrDefault(false) } }
    withTimeoutOrNull(TRACKERS_TIMEOUT_MS) { asked.joinAll() }
    val answered = asked.count { it.isCompleted && !it.isCancelled && it.await() }
    questions.cancel()
    return answered to asked.size
}

/** The 16-byte "connect" request of the UDP tracker protocol (BEP 15): it names no torrent. */
internal fun udpTrackerConnectRequest(transactionId: Int): ByteArray {
    val magic = 0x41727101980L
    return ByteArray(16) { index ->
        when (index) {
            in 0..7 -> (magic ushr (8 * (7 - index))).toByte()
            in 12..15 -> (transactionId ushr (8 * (15 - index))).toByte()
            else -> 0
        }
    }
}

/** True for the answer to [udpTrackerConnectRequest] with the same [transactionId]. */
internal fun isUdpTrackerConnectAnswer(data: ByteArray, length: Int, transactionId: Int): Boolean =
    length >= 16 &&
        (0..3).all { data[it] == 0.toByte() } &&
        (0..3).all { data[4 + it] == (transactionId ushr (8 * (3 - it))).toByte() }
