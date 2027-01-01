package com.nuvio.app.features.tmdb

private const val TMDB_W1280_IMAGE_PREFIX = "https://image.tmdb.org/t/p/w1280/"
private const val TMDB_ORIGINAL_IMAGE_PREFIX = "https://image.tmdb.org/t/p/original/"

internal fun originalTmdbImageUrl(imageUrl: String?): String? {
    if (imageUrl == null || !imageUrl.startsWith(TMDB_W1280_IMAGE_PREFIX)) return imageUrl

    return TMDB_ORIGINAL_IMAGE_PREFIX + imageUrl.removePrefix(TMDB_W1280_IMAGE_PREFIX)
}

private const val TMDB_IMAGE_BASE = "https://image.tmdb.org/t/p/"
private const val TMDB_ORIGINAL_SIZE = "original"
private const val TMDB_LARGEST_SIZED = "w1280"
private val TmdbWidthSizesPx = intArrayOf(92, 154, 185, 342, 500, 780, 1280)

/** Smallest TMDB size segment covering [displayWidthPx]; "original" only above 1280 px. */
internal fun tmdbSizeSegmentForDisplayWidth(displayWidthPx: Int): String =
    TmdbWidthSizesPx.firstOrNull { it >= displayWidthPx }?.let { "w$it" } ?: TMDB_ORIGINAL_SIZE

/**
 * Returns [imageUrl] with its TMDB size segment matched to the drawn width in device pixels, never
 * larger than the segment the URL already has. With an unknown width, "original" becomes w1280.
 * Non-TMDB URLs, SVGs and non-width segments (h632) are returned unchanged.
 */
internal fun tmdbImageUrlForDisplayWidth(imageUrl: String, displayWidthPx: Int?): String {
    if (!imageUrl.startsWith(TMDB_IMAGE_BASE)) return imageUrl
    val sizeEnd = imageUrl.indexOf('/', TMDB_IMAGE_BASE.length)
    if (sizeEnd < 0) return imageUrl
    val path = imageUrl.substring(sizeEnd)
    if (path.substringBefore('?').endsWith(".svg", ignoreCase = true)) return imageUrl
    val currentSize = imageUrl.substring(TMDB_IMAGE_BASE.length, sizeEnd)
    val currentWidth = tmdbSizeSegmentWidth(currentSize) ?: return imageUrl
    val wantedSize = when {
        displayWidthPx != null && displayWidthPx > 0 -> tmdbSizeSegmentForDisplayWidth(displayWidthPx)
        currentSize == TMDB_ORIGINAL_SIZE -> TMDB_LARGEST_SIZED
        else -> return imageUrl
    }
    val wantedWidth = tmdbSizeSegmentWidth(wantedSize) ?: return imageUrl
    if (wantedWidth >= currentWidth) return imageUrl
    return TMDB_IMAGE_BASE + wantedSize + path
}

/** [imageUrl] at every TMDB size, itself first; other addresses have no variants. */
internal fun tmdbImageUrlVariants(imageUrl: String): Set<String> {
    val sizeEnd = if (imageUrl.startsWith(TMDB_IMAGE_BASE)) imageUrl.indexOf('/', TMDB_IMAGE_BASE.length) else -1
    if (sizeEnd < 0) return setOf(imageUrl)
    val path = imageUrl.substring(sizeEnd)
    return buildSet {
        add(imageUrl)
        TmdbWidthSizesPx.forEach { width -> add(TMDB_IMAGE_BASE + "w" + width + path) }
        add(TMDB_IMAGE_BASE + TMDB_ORIGINAL_SIZE + path)
    }
}

private fun tmdbSizeSegmentWidth(size: String): Int? = when {
    size == TMDB_ORIGINAL_SIZE -> Int.MAX_VALUE
    size.startsWith('w') -> size.substring(1).toIntOrNull()?.takeIf { it > 0 }
    else -> null
}
