package com.nuvio.app.core.ui

import android.app.Application
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class VideoDisplayModeTest {
    // A typical 4K TV mode list (one resolution).
    private val tvModes = listOf(
        DisplayModeOption(1, 60f),
        DisplayModeOption(2, 59.94006f),
        DisplayModeOption(3, 50f),
        DisplayModeOption(4, 30f),
        DisplayModeOption(5, 29.97003f),
        DisplayModeOption(6, 25f),
        DisplayModeOption(7, 24f),
        DisplayModeOption(8, 23.976025f),
    )

    @AfterTest
    fun resetFrameRate() {
        VideoContentFrameRate.onChange = null
        VideoContentFrameRate.update(null)
    }

    @Test
    fun filmRatesPickTheExactCinemaMode() {
        assertEquals(8, videoDisplayModeId(23.976f, currentModeId = 1, modes = tvModes))
        assertEquals(8, videoDisplayModeId(23.97602f, currentModeId = 1, modes = tvModes))
        assertEquals(7, videoDisplayModeId(24f, currentModeId = 1, modes = tvModes))
    }

    @Test
    fun palRatesPreferTheHighestFittingMode() {
        assertEquals(3, videoDisplayModeId(25f, currentModeId = 1, modes = tvModes))
        assertEquals(3, videoDisplayModeId(50f, currentModeId = 1, modes = tvModes))
    }

    @Test
    fun aFittingCurrentModeIsKeptSoNoSwitchHappens() {
        assertEquals(1, videoDisplayModeId(30f, currentModeId = 1, modes = tvModes))
        assertEquals(1, videoDisplayModeId(60f, currentModeId = 1, modes = tvModes))
        assertEquals(6, videoDisplayModeId(25f, currentModeId = 6, modes = tvModes))
        assertEquals(2, videoDisplayModeId(29.97f, currentModeId = 2, modes = tvModes))
    }

    @Test
    fun ntscRatesDoNotMatchIntegerModes() {
        assertEquals(2, videoDisplayModeId(29.97f, currentModeId = 1, modes = tvModes))
        assertEquals(2, videoDisplayModeId(59.94f, currentModeId = 1, modes = tvModes))
    }

    @Test
    fun higherMultiplesAreUsedWhenNoExactModeExists() {
        val modes = listOf(DisplayModeOption(1, 60f), DisplayModeOption(2, 120f))
        assertEquals(2, videoDisplayModeId(24f, currentModeId = 1, modes = modes))
        assertNull(videoDisplayModeId(23.976f, currentModeId = 1, modes = modes))
    }

    @Test
    fun noModeWhenNothingFitsOrTheRateIsUnknown() {
        val sixtyOnly = listOf(DisplayModeOption(1, 60f))
        assertNull(videoDisplayModeId(24f, currentModeId = 1, modes = sixtyOnly))
        assertNull(videoDisplayModeId(25f, currentModeId = 1, modes = sixtyOnly))
        assertNull(videoDisplayModeId(-1f, currentModeId = 1, modes = tvModes))
        assertNull(videoDisplayModeId(0f, currentModeId = 1, modes = tvModes))
        assertNull(videoDisplayModeId(Float.NaN, currentModeId = 1, modes = tvModes))
        assertNull(videoDisplayModeId(24f, currentModeId = 1, modes = emptyList()))
    }

    @Test
    fun frameRateUpdatesNotifyOnlyOnRealChanges() {
        var changes = 0
        VideoContentFrameRate.onChange = { changes++ }
        VideoContentFrameRate.update(23.976f)
        VideoContentFrameRate.update(23.976f)
        assertEquals(1, changes)
        assertEquals(23.976f, VideoContentFrameRate.fps)
        // Format.NO_VALUE (-1) means unknown, which clears the request.
        VideoContentFrameRate.update(-1f)
        assertNull(VideoContentFrameRate.fps)
        VideoContentFrameRate.update(null)
        assertEquals(2, changes)
    }
}
