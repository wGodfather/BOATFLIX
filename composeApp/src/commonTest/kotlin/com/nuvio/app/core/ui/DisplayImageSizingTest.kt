package com.nuvio.app.core.ui

import com.nuvio.app.features.tmdb.tmdbSizeSegmentForDisplayWidth
import kotlin.math.ceil
import kotlin.test.Test
import kotlin.test.assertEquals

class DisplayImageSizingTest {

    private fun devicePx(dp: Int, density: Float): Int = ceil(dp * density).toInt()

    private fun tmdbSizeFor(dp: Int, density: Float): String =
        tmdbSizeSegmentForDisplayWidth(displayImageBucketPx(devicePx(dp, density)))

    @Test
    fun `drawn size rounds up to the next bucket`() {
        assertEquals(92, displayImageBucketPx(1))
        assertEquals(154, displayImageBucketPx(150))
        assertEquals(256, displayImageBucketPx(225))
        assertEquals(342, displayImageBucketPx(342))
        assertEquals(500, displayImageBucketPx(343))
        assertEquals(1280, displayImageBucketPx(1100))
        assertEquals(1920, displayImageBucketPx(1920))
    }

    @Test
    fun `bucket is capped at 3840 px`() {
        assertEquals(3840, displayImageBucketPx(3840))
        assertEquals(3840, displayImageBucketPx(5120))
    }

    @Test
    fun `poster follows display density`() {
        assertEquals("w154", tmdbSizeFor(dp = 150, density = 1.0f))
        assertEquals("w342", tmdbSizeFor(dp = 150, density = 1.5f))
        assertEquals("w342", tmdbSizeFor(dp = 150, density = 2.0f))
        assertEquals("w342", tmdbSizeFor(dp = 220, density = 1.5f))
        assertEquals("w500", tmdbSizeFor(dp = 220, density = 2.0f))
    }

    @Test
    fun `hero uses w1280 up to 1280 device px`() {
        assertEquals("w1280", tmdbSizeFor(dp = 1280, density = 1.0f))
        assertEquals("w1280", tmdbSizeFor(dp = 1024, density = 1.25f))
        assertEquals("original", tmdbSizeFor(dp = 1280, density = 1.5f))
        assertEquals("original", tmdbSizeFor(dp = 1366, density = 2.0f))
    }

    @Test
    fun `4K wide hero uses original`() {
        assertEquals(3840, displayImageBucketPx(devicePx(dp = 3840, density = 1.0f)))
        assertEquals("original", tmdbSizeFor(dp = 3840, density = 1.0f))
        assertEquals("original", tmdbSizeFor(dp = 1920, density = 2.0f))
    }
}
