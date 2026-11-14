package com.nuvio.app.core.ui

import coil3.ComponentRegistry

internal actual val platformProvidesImageLoader: Boolean = false

internal actual fun ComponentRegistry.Builder.addPlatformImageComponents() {
    add(SkiaGifDecoder.Factory())
    add(TmdbDisplaySizeMapper())
    add(DesktopRasterImageDecoder.Factory())
}
