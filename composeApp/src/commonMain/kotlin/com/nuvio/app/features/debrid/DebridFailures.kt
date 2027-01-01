package com.nuvio.app.features.debrid

// "BAD_TOKEN", "AUTH_ERROR", "NO_AUTH", "Not logged in"
private val accountMarkers = listOf("bad_token", "auth_error", "no_auth", "not logged in", "invalid token")
// "MONTHLY_LIMIT", "COOLDOWN_LIMIT", "ACTIVE_LIMIT", "Fair use limit reached"
private val limitMarkers = listOf("limit", "fair use", "too many requests")

/** What the refusal of a debrid service means for the viewer. [error]: the code and text the service sent, if any. */
internal fun debridFailure(status: Int, error: String? = null): DirectDebridResolveResult {
    val text = error.orEmpty().lowercase()
    return when {
        status == 401 || status == 403 || accountMarkers.any { it in text } -> DirectDebridResolveResult.Unauthorized
        status == 429 || limitMarkers.any { it in text } -> DirectDebridResolveResult.LimitReached
        status == 409 || "cache" in text -> DirectDebridResolveResult.NotCached
        status == 404 || status == 410 -> DirectDebridResolveResult.Stale
        else -> DirectDebridResolveResult.Error
    }
}

internal fun DebridApiResponse<out TorboxEnvelopeDto<*>>.torboxFailure(): DirectDebridResolveResult =
    debridFailure(status, listOfNotNull(body?.error, body?.detail).joinToString(" "))
