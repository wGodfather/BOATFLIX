package com.nuvio.app.core.diagnostics

private val magnetPattern = Regex("""magnet:\?[^\s"'<>]*""", RegexOption.IGNORE_CASE)
private val infoHashPattern = Regex("""xt=urn:btih:([0-9a-z]+)""", RegexOption.IGNORE_CASE)
private val httpUrlPattern = Regex("""(https?)://([^\s/?#"'<>]*)[^\s"'<>]*""", RegexOption.IGNORE_CASE)

// An info hash outside a magnet link, as TorrServer writes it: SHA-1, or SHA-256 for v2 torrents.
private val bareHashPattern =
    Regex("""(?<![0-9a-z])([0-9a-f]{8})[0-9a-f]{32}(?:[0-9a-f]{24})?(?![0-9a-z])""", RegexOption.IGNORE_CASE)

// The names of watched and downloaded files in the lines of TorrServer and of the downloads log.
private val torrentNamePattern =
    Regex("""\b((?:create|close) cache for: )(?!<name>).*?( [0-9a-f]{40,64})?$""", RegexOption.IGNORE_CASE)
private val downloadNamePattern =
    Regex("""\b(leftover partial download ).+(?= \(\d+ bytes\))""", RegexOption.IGNORE_CASE)

// Anything with two colons, such as a time; [isIpv6Address] decides.
private val ipv6CandidatePattern =
    Regex("""(?<![\w:.])(?=[0-9a-f]*:[0-9a-f]*:)[0-9a-f:]{2,39}(?![\w:]|\.\d)""", RegexOption.IGNORE_CASE)
private val ipv4Pattern = Regex("""(?<![\d.])(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})(?!\.?\d)""")

// A whole Authorization or Cookie value goes: it can hold several words or pairs.
private val credentialHeaderPattern =
    Regex("""\b((?:proxy-)?authorization|(?:set-)?cookie)(["']?\s*[:=]\s*["']?)[^"'|,}\]]+""", RegexOption.IGNORE_CASE)
private val secretValuePattern = Regex(
    """\b([a-z_-]{0,32}(?:api[_-]?key|token|secret|password|passwd))(["']?\s*[:=]\s*["']?)[^\s"'&|,;}\]]+""",
    RegexOption.IGNORE_CASE,
)
private val bareTokenPattern =
    Regex("""\b(?:bearer\s+[a-z0-9._~+/=-]{16,}|eyJ[a-z0-9_-]{10,}\.[a-z0-9._-]+)""", RegexOption.IGNORE_CASE)

/**
 * Removes personal data from a diagnostics log line: a magnet link keeps the first 8 characters of
 * its info hash, as does a hash on its own, names of torrents and downloads in known log lines are
 * removed, an http(s) URL keeps only scheme, host and port, IP addresses other than
 * loopback and unspecified ones are masked, credentials written as `name: value` or `name=value` and bearer
 * tokens are removed, and the [homeDir] prefix of a path becomes `~`.
 */
internal fun redactLogLine(line: String, homeDir: String? = null): String {
    var text = line
    val home = homeDir?.trimEnd('/', '\\')?.takeIf { it.length > 1 }
    if (home != null) {
        listOf(home, home.replace('\\', '/')).distinct().forEach { prefix ->
            text = Regex(Regex.escape(prefix) + """(?=[\\/\s"':;,)\]]|$)""", RegexOption.IGNORE_CASE)
                .replace(text, "~")
        }
    }
    text = magnetPattern.replace(text) { match ->
        val hash = infoHashPattern.find(match.value)?.groupValues?.get(1)?.take(8)?.lowercase()
        "magnet:${hash.orEmpty()}…"
    }
    text = torrentNamePattern.replace(text) { match -> "${match.groupValues[1]}<name>${match.groupValues[2]}" }
    text = downloadNamePattern.replace(text) { match -> "${match.groupValues[1]}<file>" }
    text = bareHashPattern.replace(text) { match -> "${match.groupValues[1].lowercase()}…" }
    text = httpUrlPattern.replace(text) { match ->
        "${match.groupValues[1]}://${match.groupValues[2].substringAfterLast('@')}"
    }
    text = credentialHeaderPattern.replace(text) { match ->
        "${match.groupValues[1]}${match.groupValues[2]}<redacted>"
    }
    text = secretValuePattern.replace(text) { match ->
        "${match.groupValues[1]}${match.groupValues[2]}<redacted>"
    }
    text = bareTokenPattern.replace(text, "<redacted>")
    text = ipv6CandidatePattern.replace(text) { match ->
        if (match.value != "::1" && isIpv6Address(match.value)) "<ip>" else match.value
    }
    return ipv4Pattern.replace(text) { match ->
        val octets = match.groupValues.drop(1).map { it.toInt() }
        when {
            octets.any { it > 255 } -> match.value
            octets[0] == 127 || octets.all { it == 0 } -> match.value
            else -> "<ip>"
        }
    }
}

/** Eight groups, or fewer around one "::". Without a digit it is more likely a name such as a::b. */
private fun isIpv6Address(text: String): Boolean {
    val halves = text.split("::")
    val groups = halves.flatMap { half -> if (half.isEmpty()) emptyList() else half.split(':') }
    return text.any { it in '0'..'9' } &&
        groups.all { it.length in 1..4 } &&
        if (halves.size == 1) groups.size == 8 else halves.size == 2 && groups.size <= 7
}
