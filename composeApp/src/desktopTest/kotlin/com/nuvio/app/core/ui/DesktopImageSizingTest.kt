package com.nuvio.app.core.ui

import coil3.BitmapImage
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import coil3.size.Precision
import coil3.size.Scale
import coil3.size.Size
import kotlinx.coroutines.runBlocking
import okio.Buffer
import okio.FileSystem
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DesktopImageSizingTest {

    private val context = PlatformContext.INSTANCE

    @Test
    fun `fill downscales to cover the requested box`() {
        val size = desktopDecodedImageSize(
            srcWidth = 1000, srcHeight = 1500,
            dstWidth = 342, dstHeight = 500,
            fill = true, allowUpscale = false,
            maxWidth = 4096, maxHeight = 4096,
        )
        assertEquals(342 to 513, size)
    }

    @Test
    fun `fit downscales to fit inside the requested box`() {
        val size = desktopDecodedImageSize(
            srcWidth = 1000, srcHeight = 1500,
            dstWidth = 342, dstHeight = 500,
            fill = false, allowUpscale = false,
            maxWidth = 4096, maxHeight = 4096,
        )
        assertEquals(333 to 500, size)
    }

    @Test
    fun `inexact request never upscales a smaller source`() {
        val size = desktopDecodedImageSize(
            srcWidth = 342, srcHeight = 513,
            dstWidth = 1024, dstHeight = 1536,
            fill = true, allowUpscale = false,
            maxWidth = 4096, maxHeight = 4096,
        )
        assertEquals(342 to 513, size)
    }

    @Test
    fun `undefined dimension follows the defined one and max bitmap size caps`() {
        assertEquals(
            500 to 750,
            desktopDecodedImageSize(1000, 1500, 500, null, fill = true, allowUpscale = false, maxWidth = null, maxHeight = null),
        )
        assertEquals(
            4096 to 2304,
            desktopDecodedImageSize(7680, 4320, null, null, fill = false, allowUpscale = false, maxWidth = 4096, maxHeight = 4096),
        )
    }

    @Test
    fun `mapper picks the tmdb size for the requested width`() {
        val mapper = TmdbDisplaySizeMapper()
        val poster = "https://image.tmdb.org/t/p/w500/poster.jpg"
        val hero = "https://image.tmdb.org/t/p/original/backdrop.jpg"

        assertEquals(
            "https://image.tmdb.org/t/p/w342/poster.jpg",
            mapper.map(poster, Options(context = context, size = Size(342, 500))),
        )
        assertEquals(
            "https://image.tmdb.org/t/p/w1280/backdrop.jpg",
            mapper.map(hero, Options(context = context, size = Size(1280, 720))),
        )
        assertNull(mapper.map(hero, Options(context = context, size = Size(3840, 2160))))
        assertNull(mapper.map("https://example.com/poster.jpg", Options(context = context, size = Size(342, 500))))
    }

    @Test
    fun `mapper leaves requests with an explicit disk cache key alone`() {
        val options = Options(context = context, size = Size(154, 231), diskCacheKey = "avatar")

        assertNull(TmdbDisplaySizeMapper().map("https://image.tmdb.org/t/p/w500/photo.jpg", options))
    }

    @Test
    fun `decoder downscales a large png once and marks it sampled`() = runBlocking {
        val decoder = assertNotNull(
            DesktopRasterImageDecoder.Factory().create(
                fetchResult(pngBytes(width = 1000, height = 1500), "image/png"),
                Options(context = context, size = Size(342, 500), scale = Scale.FILL, precision = Precision.INEXACT),
                ImageLoader.Builder(context).build(),
            ),
        )

        val result = assertNotNull(decoder.decode())

        val image = assertIs<BitmapImage>(result.image)
        assertEquals(342, image.width)
        assertEquals(513, image.height)
        assertTrue(result.isSampled)
    }

    @Test
    fun `decoder keeps a source that already fits`() = runBlocking {
        val decoder = assertNotNull(
            DesktopRasterImageDecoder.Factory().create(
                fetchResult(pngBytes(width = 342, height = 513), null),
                Options(context = context, size = Size(500, 750), scale = Scale.FILL, precision = Precision.INEXACT),
                ImageLoader.Builder(context).build(),
            ),
        )

        val result = assertNotNull(decoder.decode())

        assertEquals(342, result.image.width)
        assertEquals(513, result.image.height)
        assertFalse(result.isSampled)
    }

    @Test
    fun `decoder declines svg so the svg decoder still handles it`() {
        val svg = "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"10\" height=\"10\"/>".encodeToByteArray()

        assertNull(
            DesktopRasterImageDecoder.Factory().create(
                fetchResult(svg, "image/svg+xml"),
                Options(context = context, size = Size(100, 100)),
                ImageLoader.Builder(context).build(),
            ),
        )
    }

    private fun fetchResult(bytes: ByteArray, mimeType: String?): SourceFetchResult =
        SourceFetchResult(
            source = ImageSource(Buffer().write(bytes), FileSystem.SYSTEM),
            mimeType = mimeType,
            dataSource = DataSource.NETWORK,
        )

    private fun pngBytes(width: Int, height: Int): ByteArray {
        val bitmap = Bitmap()
        bitmap.allocN32Pixels(width, height)
        bitmap.erase(0xFF336699.toInt())
        val image = Image.makeFromBitmap(bitmap)
        return try {
            assertNotNull(image.encodeToData(EncodedImageFormat.PNG)).bytes
        } finally {
            image.close()
            bitmap.close()
        }
    }
}
