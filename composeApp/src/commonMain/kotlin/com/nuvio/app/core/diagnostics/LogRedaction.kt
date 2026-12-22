package com.nuvio.app.core.diagnostics

private val magnetPattern = Regex("""magnet:\?[^\s"'<>]*""", RegexOption.IGNORE_CASE)
private val infoHashPattern = Regex("""xt=urn:btih:([0-9a-z]+)""", RegexOption.IGNORE_CASE)
private val httpUrlPattern = Regex("""(https?)://([^\s/?#"'<>]*)[^\s"'<>]*""", RegexOption.IGNORE_CASE)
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
 * its info hash, an http(s) URL keeps only scheme, host and port, IPv4 addresses other than
 * loopback and 0.0.0.0 are masked, credentials written as `name: value` or `name=value` and bearer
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
    return ipv4Pattern.replace(text) { match ->
        val octets = match.groupValues.drop(1).map { it.toInt() }
        when {
            octets.any { it > 255 } -> match.value
            octets[0] == 127 || octets.all { it == 0 } -> match.value
            else -> "<ip>"
        }
    }
}
