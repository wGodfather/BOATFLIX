package com.nuvio.app.features.player

import android.app.Application
import androidx.media3.common.PlaybackException
import androidx.media3.exoplayer.DefaultRenderersFactory
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PlayerPlaybackRecoveryTest {
    private val on = DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
    private val prefer = DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
    private val off = DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF

    private val capabilityErrors = listOf(
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
    )
    private val transientErrors = listOf(
        PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FAILED,
        PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED,
    )

    @Test
    fun capabilityErrorsFallBackToAppDecodersAtOnce() {
        for (code in capabilityErrors) {
            assertEquals(
                DecoderErrorAction.FallBackToAppDecoders,
                decoderErrorAction(code, on, on, sameDecoderRetryUsed = false),
            )
        }
    }

    @Test
    fun aSingleTransientDecoderErrorKeepsTheSameDecoders() {
        for (code in transientErrors) {
            assertEquals(
                DecoderErrorAction.RetryWithSameDecoders,
                decoderErrorAction(code, on, on, sameDecoderRetryUsed = false),
            )
        }
    }

    @Test
    fun aRepeatedTransientDecoderErrorFallsBack() {
        for (code in transientErrors) {
            assertEquals(
                DecoderErrorAction.FallBackToAppDecoders,
                decoderErrorAction(code, on, on, sameDecoderRetryUsed = true),
            )
        }
    }

    @Test
    fun nonDecoderErrorsNeverChangeDecoders() {
        for (code in listOf(
            PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
            PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
            PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW,
        )) {
            assertEquals(DecoderErrorAction.Report, decoderErrorAction(code, on, on, sameDecoderRetryUsed = false))
        }
    }

    @Test
    fun fallbackHappensOnceAndOnlyWhenTheSettingAllowsIt() {
        val failure = PlaybackException.ERROR_CODE_DECODER_INIT_FAILED
        assertEquals(DecoderErrorAction.Report, decoderErrorAction(failure, on, prefer, sameDecoderRetryUsed = false))
        assertEquals(DecoderErrorAction.Report, decoderErrorAction(failure, off, off, sameDecoderRetryUsed = false))
        assertEquals(DecoderErrorAction.Report, decoderErrorAction(failure, prefer, prefer, sameDecoderRetryUsed = false))
        val decode = PlaybackException.ERROR_CODE_DECODING_FAILED
        assertEquals(DecoderErrorAction.Report, decoderErrorAction(decode, on, prefer, sameDecoderRetryUsed = true))
        assertEquals(DecoderErrorAction.Report, decoderErrorAction(decode, off, off, sameDecoderRetryUsed = true))
    }

    @Test
    fun retryResumesFromTheLastKnownPosition() {
        assertEquals(1_234_000L, retryStartPositionMs(1_234_000L, initialPositionMs = 600_000L, isLive = false))
        assertEquals(1_234_000L, retryStartPositionMs(1_234_000L, initialPositionMs = null, isLive = false))
    }

    @Test
    fun retryFallsBackToTheInitialPositionWhenNoneIsKnown() {
        assertEquals(600_000L, retryStartPositionMs(0L, initialPositionMs = 600_000L, isLive = false))
        assertEquals(600_000L, retryStartPositionMs(null, initialPositionMs = 600_000L, isLive = false))
        assertNull(retryStartPositionMs(0L, initialPositionMs = null, isLive = false))
        assertNull(retryStartPositionMs(-5L, initialPositionMs = 0L, isLive = false))
    }

    @Test
    fun liveStreamsDoNotResumeAtAStalePosition() {
        assertNull(retryStartPositionMs(90_000L, initialPositionMs = null, isLive = true))
    }
}
