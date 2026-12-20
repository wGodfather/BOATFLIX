package com.nuvio.app.features.addons

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/** Waits before retry 1, 2, ... of a failed manifest fetch; its size is the number of retries. */
internal val MANIFEST_RETRY_BACKOFF_MS: List<Long> = listOf(1_500L, 4_000L)

/** How long the sources screen waits for a manifest that is still loading before skipping that addon. */
internal const val MANIFEST_WAIT_FOR_SOURCES_MS: Long = 5_000L

/** An enabled addon whose manifest has not loaded yet but is being fetched (or retried) right now. */
internal fun List<ManagedAddon>.hasManifestsStillLoading(): Boolean =
    any { it.enabled && it.manifest == null && it.isRefreshing }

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
