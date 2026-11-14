package com.nuvio.app.core.ui

import coil3.ComponentRegistry

internal actual fun ComponentRegistry.Builder.addPlatformImageComponents() = Unit

internal actual val platformProvidesImageLoader: Boolean = false