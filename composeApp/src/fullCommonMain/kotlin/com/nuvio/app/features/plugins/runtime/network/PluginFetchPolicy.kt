package com.nuvio.app.features.plugins.runtime.network

import com.nuvio.app.features.plugins.resolvePluginHostAddresses

/**
 * The optional BOAT desktop helper (desktop/desktop_hls_bridge.js in the BOAT sources). The BOAT plugin
 * probes it for HLS playlists and TMDB transport; it is the only local address plugins may reach.
 */
internal const val BOAT_DESKTOP_HELPER_ORIGIN = "http://127.0.0.1:18765"

/** Exact origins (scheme://host:port) plugin fetches may reach although they are local. */
internal var pluginFetchAllowedLocalOrigins: Set<String> = setOf(BOAT_DESKTOP_HELPER_ORIGIN)

internal const val LOCAL_NETWORK_BLOCKED ="Blocked plugin request to a local or private network address"
private const val INVALID_URL_BLOCKED = "Blocked plugin request: only valid http and https URLs are allowed"
private val blockedHostSuffixes = listOf(".localhost", ".local", ".internal", ".home.arpa", ".lan")

internal class PluginFetchBlockedException(message: String) : Exception(message)

internal class PluginFetchTarget(
    val scheme: String,
    /** Percent-decoded, lower-case host as written in the URL; IPv6 keeps its brackets. */
    val host: String,
    val port: Int,
    /** The address when the host is an IP literal (any IPv4 notation the resolver accepts). */
    val address: ByteArray?,
) {
    val origin: String get() = "$scheme://$host:$port"
}

/** Parses an http(s) URL the way the HTTP clients find its host; null when it is not a usable http(s) URL. */
internal fun parsePluginFetchTarget(url: String): PluginFetchTarget? {
    val trimmed = url.trim()
    val colon = trimmed.indexOf(':')
    if (colon <= 0) return null
    val scheme = trimmed.substring(0, colon).lowercase()
    val defaultPort = when (scheme) {
        "http" -> 80
        "https" -> 443
        else -> return null
    }
    var start = colon + 1
    while (start < trimmed.length && trimmed[start] == '/') start++
    var end = start
    while (end < trimmed.length && trimmed[end] !in "/?#") end++
    val authority = trimmed.substring(start, end)
    // Clients disagree on backslashes, spaces and control characters around the host; refuse them.
    if (authority.any { it.code <= 0x20 || it.code >= 0x7f || it in "\\\"<>^`{|}" }) return null

    val hostAndPort = authority.substring(authority.lastIndexOf('@') + 1)
    val rawHost: String
    val portText: String?
    if (hostAndPort.startsWith("[")) {
        val close = hostAndPort.indexOf(']')
        if (close < 0) return null
        rawHost = hostAndPort.substring(0, close + 1)
        val rest = hostAndPort.substring(close + 1)
        portText = when {
            rest.isEmpty() -> null
            rest.startsWith(":") -> rest.substring(1)
            else -> return null
        }
    } else {
        val portColon = hostAndPort.indexOf(':')
        rawHost = if (portColon < 0) hostAndPort else hostAndPort.substring(0, portColon)
        portText = if (portColon < 0) null else hostAndPort.substring(portColon + 1)
    }
    val port = when {
        portText.isNullOrEmpty() -> defaultPort
        portText.length > 5 || portText.any { it !in '0'..'9' } -> return null
        else -> portText.toInt().takeIf { it in 1..65535 } ?: return null
    }

    val host = percentDecodeAscii(rawHost)?.lowercase() ?: return null
    if (host.isEmpty()) return null
    if (host.startsWith("[")) {
        if (!host.endsWith("]")) return null
        val address = parseIpv6(host.substring(1, host.length - 1)) ?: return null
        return PluginFetchTarget(scheme, host, port, address)
    }
    val name = host.trimEnd('.')
    if (name.isEmpty() || name.any { !(it in 'a'..'z' || it in '0'..'9' || it == '.' || it == '-' || it == '_') }) {
        return null
    }
    val lastLabel = name.substringAfterLast('.')
    val endsInNumber = lastLabel.isNotEmpty() && (
        lastLabel.all { it in '0'..'9' } ||
            (lastLabel.startsWith("0x") && lastLabel.drop(2).all { it.digitToIntOrNull(16) != null })
        )
    val address = if (endsInNumber) (parseIpv4(name) ?: return null) else null
    return PluginFetchTarget(scheme, host, port, address)
}

/** Why a plugin may not fetch [url], judged from the URL alone; null when the URL is allowed. */
internal fun pluginFetchUrlBlockReason(url: String): String? {
    val target = parsePluginFetchTarget(url) ?: return INVALID_URL_BLOCKED
    if (target.origin in pluginFetchAllowedLocalOrigins) return null
    val address = target.address
    val blocked = if (address != null) isBlockedPluginAddress(address) else isBlockedPluginHostName(target.host.trimEnd('.'))
    return if (blocked) LOCAL_NETWORK_BLOCKED else null
}

/** Throws [PluginFetchBlockedException] when a plugin may not fetch [url], including names resolving to local addresses. */
internal suspend fun requirePluginFetchAllowed(
    url: String,
    resolveHost: suspend (String) -> List<ByteArray>? = ::resolvePluginHostAddresses,
) {
    pluginFetchUrlBlockReason(url)?.let { throw PluginFetchBlockedException(it) }
    val target = parsePluginFetchTarget(url) ?: throw PluginFetchBlockedException(INVALID_URL_BLOCKED)
    if (target.address != null || target.origin in pluginFetchAllowedLocalOrigins) return
    val resolved = resolveHost(target.host) ?: return
    if (resolved.any(::isBlockedPluginAddress)) throw PluginFetchBlockedException(LOCAL_NETWORK_BLOCKED)
}

/** Resolves a redirect [location] against [baseUrl]; the result is validated before it is requested. */
internal fun resolvePluginRedirectUrl(baseUrl: String, location: String): String? {
    val loc = location.trim()
    if (loc.isEmpty()) return null
    val schemeEnd = loc.indexOf(':')
    if (schemeEnd > 0 && loc[0].isAsciiLetter() &&
        loc.substring(0, schemeEnd).all { it.isAsciiLetter() || it in '0'..'9' || it in "+-." }
    ) {
        return loc
    }
    val base = baseUrl.trim()
    val colon = base.indexOf(':')
    if (colon <= 0) return null
    var authorityStart = colon + 1
    while (authorityStart < base.length && base[authorityStart] == '/') authorityStart++
    var authorityEnd = authorityStart
    while (authorityEnd < base.length && base[authorityEnd] !in "/?#") authorityEnd++
    val origin = base.substring(0, authorityEnd)
    val pathAndQuery = base.substring(authorityEnd).substringBefore('#')
    val path = pathAndQuery.substringBefore('?')
    return when {
        loc.startsWith("//") -> base.substring(0, colon + 1) + loc
        loc.startsWith("/") -> origin + loc
        loc.startsWith("?") -> origin + path + loc
        loc.startsWith("#") -> origin + pathAndQuery + loc
        else -> origin + path.substringBeforeLast('/', "") + "/" + loc
    }
}

internal fun isBlockedPluginAddress(address: ByteArray): Boolean {
    val bytes = address.map { it.toInt() and 0xff }
    return when (bytes.size) {
        4 -> isBlockedIpv4(bytes)
        16 -> isBlockedIpv6(bytes)
        else -> true
    }
}

private fun isBlockedPluginHostName(name: String): Boolean =
    '.' !in name || blockedHostSuffixes.any { name.endsWith(it) }

private fun isBlockedIpv4(b: List<Int>): Boolean =
    b[0] == 0 || // "this network", including the unspecified address
        b[0] == 10 ||
        b[0] == 127 ||
        (b[0] == 100 && b[1] in 64..127) || // carrier-grade NAT
        (b[0] == 169 && b[1] == 254) ||
        (b[0] == 172 && b[1] in 16..31) ||
        (b[0] == 192 && b[1] == 168) ||
        b[0] >= 224 // multicast, reserved and broadcast

private fun isBlockedIpv6(b: List<Int>): Boolean {
    val embeddedIpv4 = b.subList(12, 16)
    return when {
        (0 until 10).all { b[it] == 0 } && b[10] == 0xff && b[11] == 0xff -> isBlockedIpv4(embeddedIpv4) // ::ffff:a.b.c.d
        (0 until 12).all { b[it] == 0 } -> isBlockedIpv4(embeddedIpv4) // ::, ::1 and ::a.b.c.d
        b[0] == 0x00 && b[1] == 0x64 && b[2] == 0xff && b[3] == 0x9b && (4 until 12).all { b[it] == 0 } ->
            isBlockedIpv4(embeddedIpv4) // NAT64 64:ff9b::/96
        b[0] == 0xff -> true // multicast
        (b[0] and 0xfe) == 0xfc -> true // unique local fc00::/7
        b[0] == 0xfe && (b[1] and 0x80) == 0x80 -> true // link-local fe80::/10 and site-local fec0::/10
        else -> false
    }
}

/** inet_aton-style IPv4: one to four parts, each decimal, octal (leading 0) or hex (0x). */
private fun parseIpv4(text: String): ByteArray? {
    val parts = text.split('.')
    if (parts.size > 4) return null
    val numbers = parts.map { parseIpv4Part(it) ?: return null }
    var value = 0L
    for (index in 0 until numbers.size - 1) {
        if (numbers[index] > 255) return null
        value = value or (numbers[index] shl (24 - 8 * index))
    }
    val last = numbers.last()
    if (last >= (1L shl (8 * (5 - numbers.size)))) return null
    value = value or last
    return byteArrayOf((value shr 24).toByte(), (value shr 16).toByte(), (value shr 8).toByte(), value.toByte())
}

private fun parseIpv4Part(part: String): Long? {
    if (part.isEmpty()) return null
    val (digits, radix) = when {
        part.startsWith("0x") -> part.substring(2) to 16
        part.length > 1 && part.startsWith("0") -> part.substring(1) to 8
        else -> part to 10
    }
    if (digits.isEmpty()) return 0L
    if (digits.length > 12 || digits.any { it.digitToIntOrNull(radix) == null }) return null
    return digits.toLong(radix)
}

private fun parseIpv6(text: String): ByteArray? {
    val address = text.substringBefore('%')
    if (address.isEmpty()) return null
    val doubleColon = address.indexOf("::")
    if (doubleColon >= 0 && address.indexOf("::", doubleColon + 1) >= 0) return null
    val head = parseIpv6Groups(if (doubleColon >= 0) address.substring(0, doubleColon) else address) ?: return null
    val tail = parseIpv6Groups(if (doubleColon >= 0) address.substring(doubleColon + 2) else "") ?: return null
    val count = head.size + tail.size
    if (if (doubleColon >= 0) count > 7 else count != 8) return null
    val groups = head + List(8 - count) { 0 } + tail
    return ByteArray(16) { index -> (groups[index / 2] shr (if (index % 2 == 0) 8 else 0)).toByte() }
}

private fun parseIpv6Groups(text: String): List<Int>? {
    if (text.isEmpty()) return emptyList()
    val pieces = text.split(':')
    val groups = mutableListOf<Int>()
    pieces.forEachIndexed { index, piece ->
        if (index == pieces.lastIndex && '.' in piece) {
            val parts = piece.split('.')
            if (parts.size != 4) return null
            val octets = parts.map { part ->
                if (part.isEmpty() || part.length > 3 || part.any { it !in '0'..'9' }) return null
                part.toInt().takeIf { it <= 255 } ?: return null
            }
            groups += (octets[0] shl 8) or octets[1]
            groups += (octets[2] shl 8) or octets[3]
        } else {
            if (piece.isEmpty() || piece.length > 4 || piece.any { it.digitToIntOrNull(16) == null }) return null
            groups += piece.toInt(16)
        }
    }
    return groups
}

/** Percent-decodes [value]; null when the result is not ASCII. */
private fun percentDecodeAscii(value: String): String? {
    val out = StringBuilder(value.length)
    var index = 0
    while (index < value.length) {
        val char = value[index]
        if (char == '%' && index + 2 < value.length) {
            val high = value[index + 1].digitToIntOrNull(16)
            val low = value[index + 2].digitToIntOrNull(16)
            if (high != null && low != null) {
                val code = high * 16 + low
                if (code >= 0x80) return null
                out.append(Char(code))
                index += 3
                continue
            }
        }
        if (char.code >= 0x80) return null
        out.append(char)
        index++
    }
    return out.toString()
}

private fun Char.isAsciiLetter(): Boolean = this in 'a'..'z' || this in 'A'..'Z'
