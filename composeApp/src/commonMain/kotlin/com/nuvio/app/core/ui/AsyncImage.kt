package com.nuvio.app.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.DefaultAlpha
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImagePainter

internal enum class NuvioDesktopImageScaling {
    Auto,
    Disabled,
}

// Request sizes in device pixels; includes the TMDB widths so a bucket maps to one TMDB size.
private val DisplayImageBucketsPx = intArrayOf(92, 154, 185, 256, 342, 500, 640, 780, 1024, 1280, 1536, 1920, 2560, 3840)

/** Rounds a drawn size in device pixels up to a request bucket, capped at the largest bucket. */
internal fun displayImageBucketPx(displayPx: Int): Int =
    DisplayImageBucketsPx.firstOrNull { it >= displayPx } ?: DisplayImageBucketsPx.last()

@Composable
internal expect fun NuvioAsyncImage(
    model: Any?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    placeholder: Painter? = null,
    error: Painter? = null,
    fallback: Painter? = error,
    onLoading: ((AsyncImagePainter.State.Loading) -> Unit)? = null,
    onSuccess: ((AsyncImagePainter.State.Success) -> Unit)? = null,
    onError: ((AsyncImagePainter.State.Error) -> Unit)? = null,
    alignment: Alignment = Alignment.Center,
    contentScale: ContentScale = ContentScale.Fit,
    alpha: Float = DefaultAlpha,
    colorFilter: ColorFilter? = null,
    filterQuality: FilterQuality? = null,
    clipToBounds: Boolean = true,
    desktopImageScaling: NuvioDesktopImageScaling = NuvioDesktopImageScaling.Auto,
)
