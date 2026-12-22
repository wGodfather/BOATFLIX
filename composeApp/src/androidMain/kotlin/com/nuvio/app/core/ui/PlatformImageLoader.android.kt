package com.nuvio.app.core.ui

import android.os.Build
import coil3.ComponentRegistry
import coil3.gif.AnimatedImageDecoder
import coil3.gif.GifDecoder

internal actual fun ComponentRegistry.Builder.addPlatformImageComponents() {
    if (Build.VERSION.SDK_INT >= 28) {
        add(AnimatedImageDecoder.Factory())
    } else {
        add(GifDecoder.Factory())
    }
}

// A local address only reads a file inside the app's own sandbox here.
internal actual fun isAppImageFile(address: String): Boolean = true

internal actual val platformProvidesImageLoader: Boolean = true