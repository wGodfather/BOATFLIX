package com.nuvio.app.features.downloads

// No disc images (iso) or shortcuts: opening those from the downloads folder can start a program.
private val downloadMediaExtensions = setOf(
    "3g2", "3gp", "asf", "avi", "divx", "f4v", "flv", "m2ts", "m4v", "mk3d", "mkv", "mov", "mp4", "mpeg", "mpg",
    "mts", "ogm", "ogv", "rm", "rmvb", "ts", "vob", "webm", "wmv",
)

/**
 * The extension a downloaded file gets. The name hint and the address come from addons, so only a video extension
 * is taken from them; anything else (Movie.exe) would put a program into the downloads folder.
 */
internal fun downloadFileExtension(
    filenameHint: String?,
    sourceUrl: String,
    isTorrent: Boolean,
    isHls: Boolean,
): String = mediaExtensionOf(filenameHint.orEmpty()) ?: when {
    isTorrent -> "mkv"
    isHls -> "mp4"
    else -> mediaExtensionOf(sourceUrl.substringBefore('?').substringBefore('#')) ?: "mp4"
}

private fun mediaExtensionOf(name: String): String? =
    name.substringAfterLast('.', missingDelimiterValue = "").trim().lowercase().takeIf { it in downloadMediaExtensions }
