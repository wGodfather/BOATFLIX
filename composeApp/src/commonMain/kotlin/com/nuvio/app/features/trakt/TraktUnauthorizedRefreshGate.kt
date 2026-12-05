package com.nuvio.app.features.trakt

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val TRAKT_UNAUTHORIZED_REFRESH_COOLDOWN_MS = 30_000L

/**
 * Turns "an authorised Trakt call returned 401" into at most one forced token refresh per
 * rejected access token. Callers that queue behind a successful refresh reuse its result, and
 * callers that arrive shortly after a failed refresh for the same token do not repeat it.
 *
 * [forceRefresh] owns the outcome: it clears the credentials itself when Trakt rejects the
 * refresh token, and keeps them on transport or server failures.
 */
internal class TraktUnauthorizedRefreshGate(
    private val currentAccessToken: () -> String?,
    private val forceRefresh: suspend () -> Boolean,
    private val nowEpochMs: () -> Long = TraktPlatformClock::nowEpochMs,
    private val failureCooldownMs: Long = TRAKT_UNAUTHORIZED_REFRESH_COOLDOWN_MS,
) {
    private val mutex = Mutex()
    private var failedAccessToken: String? = null
    private var failedAtEpochMs: Long = 0L

    /** Returns true when a different, refreshed access token is now available for one retry. */
    suspend fun recover(rejectedAccessToken: String?): Boolean = mutex.withLock {
        val current = currentAccessToken()?.takeIf { it.isNotBlank() } ?: return@withLock false
        if (rejectedAccessToken != null && current != rejectedAccessToken) return@withLock true
        if (current == failedAccessToken && nowEpochMs() - failedAtEpochMs in 0L until failureCooldownMs) {
            return@withLock false
        }
        val refreshed = forceRefresh()
        val after = currentAccessToken()?.takeIf { it.isNotBlank() }
        if (refreshed && after != null && after != current) {
            failedAccessToken = null
            true
        } else {
            failedAccessToken = after
            failedAtEpochMs = nowEpochMs()
            false
        }
    }
}

internal fun traktBearerToken(headers: Map<String, String>): String? =
    headers.entries
        .firstOrNull { (name, _) -> name.equals("authorization", ignoreCase = true) }
        ?.value
        ?.trim()
        ?.removePrefix("Bearer ")
        ?.trim()
        ?.takeIf { it.isNotBlank() }
