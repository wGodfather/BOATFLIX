package com.nuvio.app.core.diagnostics

private val appDataPattern = Regex("""/data/(?:data|user(?:_de)?/\d+)/[\w.]+""")

// File names are usually the title of what is watched. They can hold spaces, so a match runs to the last known
// extension of the segment (segments are separated by '|').
private val mediaFilePattern = Regex(
    """(?:file://)?(?:~|/storage|/sdcard|/mnt|/data/media)/[^"<>|]*""" +
        """\.(mkv|mp4|m4v|avi|mov|webm|m2ts|ts|mpe?g|wmv|flv|mp3|m4a|aac|flac|ac3|srt|ass|ssa|vtt|sub|sup)\b""",
    RegexOption.IGNORE_CASE,
)
private val userFilePattern =
    Regex("""(?:/storage|/sdcard|/mnt|/data/media|~/files/downloads)/[^"<>|:]*""", RegexOption.IGNORE_CASE)
private val otherUrlPattern =
    Regex("""\b(?!https?://)([a-z][a-z0-9+.-]{1,15})://([^\s/?#"'<>]*)[^\s"'<>]*""", RegexOption.IGNORE_CASE)

/**
 * [redactLogLine] plus what only Android log lines carry: the app's data directory becomes `~`, names of media,
 * subtitle and downloaded files are removed, and URLs of any other scheme (content, file, rtmp, app links) keep
 * only scheme and host, like http ones.
 */
internal fun redactAndroidLogLine(line: String): String {
    var text = appDataPattern.replace(line, "~")
    text = mediaFilePattern.replace(text) { match -> "<file>.${match.groupValues[1]}" }
    text = userFilePattern.replace(text, "<path>")
    text = otherUrlPattern.replace(text) { match ->
        "${match.groupValues[1]}://${match.groupValues[2].substringAfterLast('@')}"
    }
    return redactLogLine(text)
}
