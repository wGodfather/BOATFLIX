package com.nuvio.app.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.painter.Painter
import coil3.Image
import coil3.SingletonImageLoader
import coil3.compose.LocalPlatformContext
import coil3.compose.asPainter
import coil3.memory.MemoryCache
import com.nuvio.app.features.tmdb.tmdbImageUrlVariants

/**
 * The first of [urls] that the image loader still holds in memory, ready to be drawn in this very frame; null when
 * there is none. Nothing is loaded and no disk is touched.
 */
@Composable
internal fun rememberPictureInMemory(urls: List<String?>): Painter? {
    val context = LocalPlatformContext.current
    return remember(context, urls) {
        runCatching {
            SingletonImageLoader.get(context).memoryCache?.pictureFor(urls)?.asPainter(context)
        }.getOrNull()
    }
}

/** A TMDB picture counts at every size it was drawn at; the largest one wins. */
internal fun MemoryCache.pictureFor(urls: List<String?>): Image? {
    val cachedKeys = keys
    return urls.firstNotNullOfOrNull { url ->
        if (url.isNullOrBlank()) return@firstNotNullOfOrNull null
        val names = tmdbImageUrlVariants(url)
        cachedKeys
            .filter { key -> key.key in names }
            .mapNotNull { key -> this[key]?.image }
            .maxByOrNull(Image::width)
    }
}
