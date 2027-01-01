package com.nuvio.app.features.addons

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/** Waits before retry 1, 2, ... of a failed manifest fetch; its size is the number of retries. */
internal val MANIFEST_RETRY_BACKOFF_MS: List<Long> = listOf(1_500L, 4_000L)

/** How long the sources screen waits for a manifest that is still loading before skipping that addon. */
internal const val MANIFEST_WAIT_FOR_SOURCES_MS: Long = 5_000L

/** The same wait when every manifest still loading has failed before: a dead addon must not hold up the others. */
internal const val FAILED_MANIFEST_WAIT_FOR_SOURCES_MS: Long = 1_500L

private const val FAILED_MANIFEST_RETRY_AFTER_MS = 30_000L
private const val FAILED_MANIFEST_RETRY_AFTER_MAX_MS = 3_600_000L

/** The latest failed manifest fetch of an addon and how many failed in a row. */
internal data class ManifestFailure(val atMs: Long, val count: Int)

/**
 * The enabled addons without a manifest that are worth asking again: the fetch at app start may have failed only
 * because the network was not up yet. Each further failure doubles the pause (30 s up to an hour).
 */
internal fun List<ManagedAddon>.manifestsToRetry(failures: Map<String, ManifestFailure>, nowMs: Long): List<String> =
    filter { it.enabled && it.manifest == null && !it.isRefreshing }.map { it.manifestUrl }.filter { url ->
        val failure = failures[url] ?: return@filter true
        val pause = (FAILED_MANIFEST_RETRY_AFTER_MS shl (failure.count - 1).coerceIn(0, 10)).coerceAtMost(FAILED_MANIFEST_RETRY_AFTER_MAX_MS)
        nowMs - failure.atMs !in 0 until pause
    }

/** How long the sources screen may wait for the manifests that are loading now. */
internal fun List<ManagedAddon>.manifestWaitForSourcesMs(failures: Map<String, ManifestFailure>): Long =
    if (any { it.enabled && it.manifest == null && it.isRefreshing && it.manifestUrl !in failures }) MANIFEST_WAIT_FOR_SOURCES_MS
    else FAILED_MANIFEST_WAIT_FOR_SOURCES_MS

/** An enabled addon whose manifest has not loaded yet but is being fetched (or retried) right now. */
internal fun List<ManagedAddon>.hasManifestsStillLoading(): Boolean =
    any { it.enabled && it.manifest == null && it.isRefreshing }

/** The text for a failed manifest fetch. When the text itself cannot be made, the raw message: nobody catches a failure there. */
internal suspend fun manifestFailureText(error: Throwable, text: suspend (Throwable) -> String?): String? =
    try {
        text(error)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Throwable) {
        error.message
    }

/**
 * Runs [block], retrying after each delay in [backoffMs] when it throws. Cancellation is never retried.
 * The last failure is rethrown once the retries are used up.
 */
internal suspend fun <T> retryManifestFetch(
    backoffMs: List<Long> = MANIFEST_RETRY_BACKOFF_MS,
    wait: suspend (Long) -> Unit = { delay(it) },
    block: suspend () -> T,
): T {
    var attempt = 0
    while (true) {
        try {
            return block()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            if (attempt >= backoffMs.size) throw error
            wait(backoffMs[attempt])
            attempt++
        }
    }
}
