package com.nuvio.app.core.ui

import coil3.ComponentRegistry
import com.nuvio.app.core.storage.DesktopStorage
import java.net.URI
import java.nio.file.Paths

// Path comparison only: asking the file system about a share address would already contact its server.
internal actual fun isAppImageFile(address: String): Boolean = runCatching {
    Paths.get(URI(address)).normalize().startsWith(DesktopStorage.cacheDir.toAbsolutePath().normalize())
}.getOrDefault(false)

internal actual val platformProvidesImageLoader: Boolean = false

internal actual fun ComponentRegistry.Builder.addPlatformImageComponents() {
    add(SkiaGifDecoder.Factory())
    add(TmdbDisplaySizeMapper())
    add(DesktopRasterImageDecoder.Factory())
}
