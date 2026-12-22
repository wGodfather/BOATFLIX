package com.nuvio.app.features.player

import android.app.Application
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlaybackException
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class MissingVideoDetectionTest {
    private val main10 = video(MimeTypes.VIDEO_H265, "hvc1.2.4.L120.90")

    private fun video(mime: String, codecs: String) =
        Format.Builder().setSampleMimeType(mime).setCodecs(codecs).setWidth(1920).setHeight(1080).build()

    private fun group(format: Format, support: Int, selected: Boolean) =
        Tracks.Group(TrackGroup(format), false, intArrayOf(support), booleanArrayOf(selected))

    private val audio = group(Format.Builder().setSampleMimeType(MimeTypes.AUDIO_AAC).build(), C.FORMAT_HANDLED, true)

    @Test
    fun videoWithoutAnyDecoderIsUndecodableAlthoughSoundPlays() {
        val tracks = Tracks(listOf(group(main10, C.FORMAT_UNSUPPORTED_SUBTYPE, selected = false), audio))
        assertTrue(tracks.hasUndecodableVideo { true })
    }

    @Test
    fun tenBitVideoOnAnEightBitDecoderIsUndecodable() {
        val tracks = Tracks(listOf(group(main10, C.FORMAT_EXCEEDS_CAPABILITIES, selected = true), audio))
        assertTrue(tracks.hasUndecodableVideo { false })
    }

    @Test
    fun aSizeAboveTheDeclaredLimitStaysWithTheDeviceDecoder() {
        val tracks = Tracks(listOf(group(main10, C.FORMAT_EXCEEDS_CAPABILITIES, selected = true), audio))
        assertFalse(tracks.hasUndecodableVideo { true })
    }

    @Test
    fun supportedVideoAudioOnlyAndEmptyTracksAreFine() {
        assertFalse(Tracks(listOf(group(main10, C.FORMAT_HANDLED, selected = true), audio)).hasUndecodableVideo { false })
        assertFalse(Tracks(listOf(audio)).hasUndecodableVideo { false })
        assertFalse(Tracks.EMPTY.hasUndecodableVideo { false })
    }

    @Test
    fun decodableVideoThatIsMerelyDeselectedIsFine() {
        assertFalse(Tracks(listOf(group(main10, C.FORMAT_HANDLED, selected = false), audio)).hasUndecodableVideo { false })
    }

    @Test
    fun dolbyVisionIsLeftToItsBaseLayer() {
        val dolby = video(MimeTypes.VIDEO_DOLBY_VISION, "dvhe.08.06")
        val tracks = Tracks(listOf(group(dolby, C.FORMAT_EXCEEDS_CAPABILITIES, selected = true), audio))
        assertFalse(tracks.hasUndecodableVideo { false })
    }

    @Test
    fun onlyAFailedVideoDecoderCountsAsAVideoDecoderFailure() {
        fun failure(format: Format, code: Int) = ExoPlaybackException.createForRenderer(
            IllegalStateException(), "renderer", 0, format, C.FORMAT_HANDLED, false, code,
        )
        val aac = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_AAC).build()
        assertTrue(failure(main10, PlaybackException.ERROR_CODE_DECODING_FAILED).isVideoDecoderFailure())
        assertTrue(failure(main10, PlaybackException.ERROR_CODE_DECODER_INIT_FAILED).isVideoDecoderFailure())
        assertFalse(failure(aac, PlaybackException.ERROR_CODE_DECODING_FAILED).isVideoDecoderFailure())
        assertFalse(failure(main10, PlaybackException.ERROR_CODE_UNSPECIFIED).isVideoDecoderFailure())
    }

    @Test
    fun watchdogFiresOnlyAfterAnUninterruptedWait() {
        val watchdog = MissingPictureWatchdog(limitMs = 1_000L)
        assertFalse(watchdog.tick(600L, waiting = true))
        assertFalse(watchdog.tick(600L, waiting = false)) // Paused, still downloading, or the picture arrived.
        assertFalse(watchdog.tick(600L, waiting = true))
        assertTrue(watchdog.tick(600L, waiting = true))
    }
}
