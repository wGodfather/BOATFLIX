package com.nuvio.app.core.ui

import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DecodeResult
import coil3.decode.Decoder
import coil3.decode.ImageSource
import coil3.fetch.SourceFetchResult
import coil3.map.Mapper
import coil3.request.Options
import coil3.request.maxBitmapSize
import coil3.size.Dimension
import coil3.size.Precision
import coil3.size.Scale
import com.nuvio.app.features.tmdb.tmdbImageUrlForDisplayWidth
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import okio.BufferedSource
import okio.ByteString.Companion.decodeHex
import okio.ByteString.Companion.encodeUtf8
import okio.use
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.Image as SkiaImage
import org.jetbrains.skia.MipmapMode

/** Picks the TMDB size segment for the size the image is requested (drawn) at. */
internal class TmdbDisplaySizeMapper : Mapper<String, String> {
    override fun map(data: String, options: Options): String? {
        // An explicit disk cache key would store a different TMDB size under the same key.
        if (options.diskCacheKey != null) return null
        return tmdbImageUrlForDisplayWidth(data, options.size.width.pxOrNull())
            .takeIf { it != data }
    }
}

/**
 * Decodes JPEG/PNG/WebP and downscales once with mipmapped filtering. Coil's own Skia decoder
 * downscales with nearest-neighbour sampling, which aliases posters.
 */
internal class DesktopRasterImageDecoder(
    private val source: ImageSource,
    private val options: Options,
) : Decoder {

    override suspend fun decode(): DecodeResult {
        val bytes = source.source().use { it.readByteArray() }
        val image = SkiaImage.makeFromEncoded(bytes)
        try {
            val maxSize = options.maxBitmapSize
            val (width, height) = desktopDecodedImageSize(
                srcWidth = image.width,
                srcHeight = image.height,
                dstWidth = options.size.width.pxOrNull(),
                dstHeight = options.size.height.pxOrNull(),
                fill = options.scale == Scale.FILL,
                allowUpscale = options.precision == Precision.EXACT,
                maxWidth = maxSize.width.pxOrNull(),
                maxHeight = maxSize.height.pxOrNull(),
            )
            val bitmap = Bitmap()
            bitmap.allocN32Pixels(width, height)
            val scaled = image.scalePixels(
                bitmap.peekPixels()!!,
                FilterMipmap(FilterMode.LINEAR, MipmapMode.LINEAR),
                false,
            )
            if (!scaled) {
                bitmap.close()
                error("Unable to decode image.")
            }
            bitmap.setImmutable()
            return DecodeResult(
                image = bitmap.asImage(),
                isSampled = width < image.width || height < image.height,
            )
        } finally {
            image.close()
        }
    }

    class Factory : Decoder.Factory {
        override fun create(
            result: SourceFetchResult,
            options: Options,
            imageLoader: ImageLoader,
        ): Decoder? {
            // Anything else (GIF, SVG, AVIF, ...) stays with the decoders registered after this one.
            if (!result.source.source().isJpegPngOrWebp()) return null
            return DesktopRasterImageDecoder(result.source, options)
        }
    }
}

/**
 * Bitmap size for a [srcWidth] x [srcHeight] image requested at [dstWidth] x [dstHeight]
 * (null = unconstrained), following Coil's FIT/FILL rules. Without [allowUpscale] the image
 * is never enlarged. [maxWidth]/[maxHeight] cap the result (null = no cap).
 */
internal fun desktopDecodedImageSize(
    srcWidth: Int,
    srcHeight: Int,
    dstWidth: Int?,
    dstHeight: Int?,
    fill: Boolean,
    allowUpscale: Boolean,
    maxWidth: Int?,
    maxHeight: Int?,
): Pair<Int, Int> {
    val widthScale = dstWidth?.let { it.toDouble() / srcWidth }
    val heightScale = dstHeight?.let { it.toDouble() / srcHeight }
    var multiplier = if (widthScale != null && heightScale != null) {
        if (fill) max(widthScale, heightScale) else min(widthScale, heightScale)
    } else {
        widthScale ?: heightScale ?: 1.0
    }
    if (!allowUpscale) multiplier = multiplier.coerceAtMost(1.0)
    if (maxWidth != null) multiplier = min(multiplier, maxWidth.toDouble() / srcWidth)
    if (maxHeight != null) multiplier = min(multiplier, maxHeight.toDouble() / srcHeight)
    return Pair(
        (srcWidth * multiplier).roundToInt().coerceAtLeast(1),
        (srcHeight * multiplier).roundToInt().coerceAtLeast(1),
    )
}

internal fun Dimension.pxOrNull(): Int? = if (this is Dimension.Pixels) px else null

private val JpegMagic = "FFD8FF".decodeHex()
private val PngMagic = "89504E470D0A1A0A".decodeHex()
private val RiffMagic = "RIFF".encodeUtf8()
private val WebpMagic = "WEBP".encodeUtf8()

private fun BufferedSource.isJpegPngOrWebp(): Boolean =
    rangeEquals(0L, JpegMagic) ||
        rangeEquals(0L, PngMagic) ||
        (rangeEquals(0L, RiffMagic) && rangeEquals(8L, WebpMagic))
