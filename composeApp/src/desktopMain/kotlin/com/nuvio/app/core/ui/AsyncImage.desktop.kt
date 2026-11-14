package com.nuvio.app.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import coil3.PlatformContext
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.compose.LocalPlatformContext
import coil3.compose.rememberConstraintsSizeResolver
import coil3.request.ImageRequest
import coil3.request.NullRequestDataException
import coil3.size.Dimension
import coil3.size.Precision
import coil3.size.Size
import coil3.size.SizeResolver

private val IsWindowsDesktop: Boolean =
    System.getProperty("os.name")
        ?.startsWith("Windows", ignoreCase = true)
        ?: false

@Composable
internal actual fun NuvioAsyncImage(
    model: Any?,
    contentDescription: String?,
    modifier: Modifier,
    placeholder: Painter?,
    error: Painter?,
    fallback: Painter?,
    onLoading: ((AsyncImagePainter.State.Loading) -> Unit)?,
    onSuccess: ((AsyncImagePainter.State.Success) -> Unit)?,
    onError: ((AsyncImagePainter.State.Error) -> Unit)?,
    alignment: Alignment,
    contentScale: ContentScale,
    alpha: Float,
    colorFilter: ColorFilter?,
    filterQuality: FilterQuality?,
    clipToBounds: Boolean,
    desktopImageScaling: NuvioDesktopImageScaling,
) {
    val context = LocalPlatformContext.current
    val effectiveDesktopImageScaling = remember(desktopImageScaling) {
        if (IsWindowsDesktop) desktopImageScaling else NuvioDesktopImageScaling.Disabled
    }
    val constraintsSizeResolver = rememberConstraintsSizeResolver()
    val bucketedSize = effectiveDesktopImageScaling != NuvioDesktopImageScaling.Disabled
    val requestModel = remember(context, model, bucketedSize, constraintsSizeResolver) {
        if (bucketedSize) {
            model.withDisplayBucketSize(context, constraintsSizeResolver)
        } else {
            model
        }
    }
    val transform: (AsyncImagePainter.State) -> AsyncImagePainter.State = remember(
        placeholder,
        error,
        fallback,
    ) {
        { state ->
            when (state) {
                is AsyncImagePainter.State.Loading -> {
                    placeholder?.let { state.copy(painter = it) } ?: state
                }
                is AsyncImagePainter.State.Success -> state
                is AsyncImagePainter.State.Error -> {
                    val fallbackPainter = if (state.result.throwable is NullRequestDataException) {
                        fallback ?: error
                    } else {
                        error
                    }
                    fallbackPainter?.let { state.copy(painter = it) } ?: state
                }
                AsyncImagePainter.State.Empty -> state
            }
        }
    }
    val onState: ((AsyncImagePainter.State) -> Unit)? = remember(onLoading, onSuccess, onError) {
        if (onLoading == null && onSuccess == null && onError == null) {
            null
        } else {
            { state ->
                when (state) {
                    is AsyncImagePainter.State.Loading -> onLoading?.invoke(state)
                    is AsyncImagePainter.State.Success -> onSuccess?.invoke(state)
                    is AsyncImagePainter.State.Error -> onError?.invoke(state)
                    AsyncImagePainter.State.Empty -> Unit
                }
            }
        }
    }

    AsyncImage(
        model = requestModel,
        contentDescription = contentDescription,
        modifier = if (bucketedSize) modifier.then(constraintsSizeResolver) else modifier,
        transform = transform,
        onState = onState,
        alignment = alignment,
        contentScale = contentScale,
        alpha = alpha,
        colorFilter = colorFilter,
        filterQuality = filterQuality ?: FilterQuality.High,
        clipToBounds = clipToBounds,
    )
}

// Requests the drawn size (layout px, density included) rounded up to a bucket. INEXACT lets a
// larger cached bitmap of the same URL serve smaller requests instead of re-decoding per size.
private fun Any?.withDisplayBucketSize(context: PlatformContext, constraints: SizeResolver): Any? {
    if (this == null) return null

    val sizeResolver = DisplayBucketSizeResolver(constraints)
    return if (this is ImageRequest) {
        if (defined.sizeResolver != null) return this
        val builder = newBuilder().size(sizeResolver)
        if (defined.precision == null) builder.precision(Precision.INEXACT)
        builder.build()
    } else {
        ImageRequest.Builder(context)
            .data(this)
            .size(sizeResolver)
            .precision(Precision.INEXACT)
            .build()
    }
}

private class DisplayBucketSizeResolver(
    private val constraints: SizeResolver,
) : SizeResolver {
    override suspend fun size(): Size {
        val size = constraints.size()
        return Size(size.width.toDisplayBucket(), size.height.toDisplayBucket())
    }

    private fun Dimension.toDisplayBucket(): Dimension =
        pxOrNull()?.let { Dimension(displayImageBucketPx(it)) } ?: this
}
