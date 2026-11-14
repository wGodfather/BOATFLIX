package com.nuvio.app

import coil3.PlatformContext
import com.nuvio.app.core.poster.CustomPosterFallbackInterceptor
import com.nuvio.app.core.ui.TmdbDisplaySizeMapper
import kotlin.test.Test
import kotlin.test.assertTrue

class AppImageLoaderTest {

    @Test
    fun `desktop image loader keeps the common and the platform components`() {
        val components = newAppImageLoader(PlatformContext.INSTANCE).components

        assertTrue(
            components.interceptors.any { it is CustomPosterFallbackInterceptor },
            "The custom poster fallback interceptor is missing from the desktop image loader",
        )
        assertTrue(
            components.mappers.any { it.first is TmdbDisplaySizeMapper },
            "The desktop display size mapper is missing from the desktop image loader",
        )
    }
}
