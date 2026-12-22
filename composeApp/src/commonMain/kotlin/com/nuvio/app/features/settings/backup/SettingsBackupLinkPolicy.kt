package com.nuvio.app.features.settings.backup

import com.nuvio.app.features.streams.hasLikelyExpiringPlaybackCredentials

/*
 * Decides which addresses may be written to a backup file. An addon address often carries its settings,
 * including debrid keys, in the path or query, and a rating poster address carries the key of its service.
 */

private const val MAX_URL_LENGTH = 2_048
private const val MANIFEST_FILE_NAME = "manifest.json"

/** Folder names that only say where an addon lives; anything else in front of the manifest may be settings. */
private val plainAddonFolders = setOf("stremio", "addon", "addons", "api", "public", "v1", "v2", "v3", "v4")

/** Hosts that serve public files, where the folders are a user, repository and branch name. */
private val publicFileHosts = setOf("raw.githubusercontent.com", "cdn.jsdelivr.net")
private const val PUBLIC_PAGES_SUFFIX = ".github.io"

/** Same services as in CustomPosterUrlResolver: their poster addresses hold a personal key. */
private val ratingPosterHosts = listOf("ratingposterdb.com", "aioratings.com", "top-posters.com", "btttr.cc")

/** Services whose images and pages are public, also on their subdomains: a random name there is not a key. */
private val publicLinkHosts = listOf(
    "tmdb.org", "themoviedb.org", "metahub.space", "kitsu.app", "kitsu.io", "media-amazon.com", "imdb.com",
    "thetvdb.com", "fanart.tv", "trakt.tv", "simkl.com", "simkl.in", "mdblist.com", "tvmaze.com", "anilist.co",
    "myanimelist.net", "imgur.com", "youtube.com", "ytimg.com",
) + publicFileHosts

/** Resizes the image whose address it is given in `url`; other parameters may hold a second address. */
private const val IMAGE_PROXY_HOST = "wsrv.nl"
private val imageProxySize = Regex("[qwh]=\\d{1,4}")

/** Folder names in image addresses that are certainly not a key. */
private val plainImageFolders = plainAddonFolders + setOf(
    "image", "images", "img", "imgs", "poster", "posters", "background", "backgrounds", "backdrop", "backdrops",
    "banner", "banners", "logo", "logos", "thumb", "thumbs", "thumbnail", "thumbnails", "cover", "covers",
    "small", "medium", "large", "original", "static", "assets", "media", "movie", "movies", "series", "anime",
)
private val imdbId = Regex("tt\\d{5,10}")

private class HttpUrlParts(val host: String, val segments: List<String>, val query: String)

private fun httpUrlParts(url: String): HttpUrlParts? {
    if (url.length > MAX_URL_LENGTH) return null
    if (url.any { it.isWhitespace() || it == '\\' || it.code < 0x20 }) return null
    val scheme = url.substringBefore("://", missingDelimiterValue = "")
    if (scheme != "https" && scheme != "http") return null
    val address = url.substringAfter("://").substringBefore('#')
    val location = address.substringBefore('?')
    val authority = location.substringBefore('/')
    // "user:password@host"
    if (authority.isEmpty() || '@' in authority) return null
    return HttpUrlParts(
        host = authority.substringBefore(':').lowercase(),
        segments = location.substringAfter('/', missingDelimiterValue = "").split('/').filter { it.isNotEmpty() },
        query = address.substringAfter('?', missingDelimiterValue = ""),
    )
}

/**
 * True for an addon or plugin repository address that cannot hold a personal key: http(s), no user info,
 * query or fragment, and in front of `manifest.json` nothing but [plainAddonFolders]. On hosts that only
 * serve public files any folder is fine.
 */
internal fun isShareableAddonUrl(url: String): Boolean {
    val parts = httpUrlParts(url) ?: return false
    if ('?' in url || '#' in url) return false
    if (parts.host in publicFileHosts || parts.host.endsWith(PUBLIC_PAGES_SUFFIX)) return true
    val folders = if (parts.segments.lastOrNull() == MANIFEST_FILE_NAME) parts.segments.dropLast(1) else parts.segments
    return folders.all { it.lowercase() in plainAddonFolders }
}

/**
 * True for an image or web page link that holds no key. [privateHosts] are hosts whose links hold a key of
 * this user, such as the custom poster service. On [publicLinkHosts] only what looks like a key is refused,
 * and a file name is not judged by its look. A short key looks like any other name, so on an unknown host
 * the folders have to be known words and there may be no query.
 */
internal fun isShareableLink(url: String, privateHosts: Set<String> = emptySet()): Boolean {
    val parts = httpUrlParts(url) ?: return false
    if ('#' in url) return false
    if (parts.host in privateHosts) return false
    if (ratingPosterHosts.any { parts.host == it || parts.host.endsWith(".$it") }) return false
    if (parts.host == IMAGE_PROXY_HOST) {
        val parameters = parts.query.split('&')
        val image = parameters.firstOrNull()?.takeIf { it.startsWith("url=") }?.removePrefix("url=") ?: return false
        return parts.segments.isEmpty() && parameters.drop(1).all(imageProxySize::matches) &&
            isShareableLink(image, privateHosts)
    }
    if (hasCredentialLikeQuery(parts.query)) return false
    if (publicLinkHosts.none { parts.host == it || parts.host.endsWith(".$it") } && !parts.host.endsWith(PUBLIC_PAGES_SUFFIX)) {
        val fileName = parts.segments.lastOrNull() ?: return false
        return parts.query.isEmpty() && '.' in fileName && !looksLikeKey(fileName) &&
            parts.segments.dropLast(1).all { it.lowercase() in plainImageFolders || imdbId.matches(it) }
    }
    return parts.segments.withIndex().none { (index, segment) ->
        val isFileName = index == parts.segments.lastIndex && '.' in segment
        !isFileName && looksLikeKey(segment)
    }
}

internal fun hostOfLink(url: String): String? = httpUrlParts(url)?.host

private fun hasCredentialLikeQuery(query: String): Boolean {
    if (query.isEmpty()) return false
    if ("?$query".hasLikelyExpiringPlaybackCredentials()) return true
    return query.split('&', ';').any { parameter ->
        val name = parameter.substringBefore('=')
        val value = parameter.substringAfter('=', missingDelimiterValue = "")
        isCredentialLikeKey(name) || "key" in name.lowercase() || looksLikeKey(name) || looksLikeKey(value)
    }
}

/**
 * Settings (`name=value`, encoded JSON) or a long run of characters that is not a readable word. Letters
 * followed by one number, such as an IMDb id, are not a key; a key switches between them more often.
 */
private fun looksLikeKey(text: String): Boolean {
    if (text.any { it in "=%|{}" }) return true
    return text.split('-', '_', '.', '~').any { run ->
        run.length >= 24 ||
            (run.length >= 8 && run.zipWithNext().count { (a, b) -> a.isDigit() != b.isDigit() } >= 2)
    }
}

/** A content id that means the same on another device: not a file path and not an address. */
internal fun isPortableContentId(id: String): Boolean =
    id.isNotBlank() &&
        "://" !in id &&
        '\\' !in id &&
        '?' !in id &&
        !id.startsWith("/") &&
        !id.contains("%3a%2f%2f", ignoreCase = true)
