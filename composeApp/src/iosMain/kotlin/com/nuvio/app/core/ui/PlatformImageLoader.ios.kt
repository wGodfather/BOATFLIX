package com.nuvio.app.core.ui

import coil3.ComponentRegistry

internal actual fun ComponentRegistry.Builder.addPlatformImageComponents() = Unit

// A local address only reads a file inside the app's own sandbox here.
internal actual fun isAppImageFile(address: String): Boolean = true

internal actual val platformProvidesImageLoader: Boolean = false