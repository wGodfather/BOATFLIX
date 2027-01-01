package com.nuvio.app.features.player

private val SourceCredentialHeaders = setOf("authorization", "proxy-authorization", "cookie")

/**
 * The headers of the video source as far as they may go with a request for [subtitleUrl]. The login of the source
 * ([SourceCredentialHeaders]) stays with the scheme, host and port it was given for: a subtitle usually comes from
 * somebody else's server.
 */
internal fun headersForSubtitle(
    subtitleUrl: String,
    sourceUrl: String,
    headers: Map<String, String>,
): Map<String, String> {
    val subtitleOrigin = urlOrigin(subtitleUrl)
    if (subtitleOrigin != null && subtitleOrigin == urlOrigin(sourceUrl)) return headers
    return headers.filterKeys { name -> name.trim().lowercase() !in SourceCredentialHeaders }
}

/** Scheme, host and port of a web address, null for anything else. */
private fun urlOrigin(url: String): String? {
    val trimmed = url.trim()
    val scheme = trimmed.substringBefore("://", missingDelimiterValue = "").lowercase()
    val defaultPort = when (scheme) {
        "http" -> "80"
        "https" -> "443"
        else -> return null
    }
    // A backslash ends the host for some HTTP clients and not for others: such an address matches nothing.
    val authority = trimmed.substringAfter("://").takeWhile { it != '/' && it != '?' && it != '#' }
    if (authority.isEmpty() || '\\' in authority) return null
    val hostAndPort = authority.substringAfterLast('@')
    val portStart = hostAndPort.lastIndexOf(':').takeIf { it > hostAndPort.lastIndexOf(']') } ?: -1
    val host = (if (portStart >= 0) hostAndPort.substring(0, portStart) else hostAndPort).lowercase().removeSuffix(".")
    val port = if (portStart >= 0) hostAndPort.substring(portStart + 1).ifEmpty { defaultPort } else defaultPort
    if (host.isEmpty()) return null
    return "$scheme://$host:$port"
}
