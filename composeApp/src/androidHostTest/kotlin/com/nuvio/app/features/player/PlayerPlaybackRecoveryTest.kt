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

    @Test
    fun `network errors of the source are asked again and file errors are not`() {
        listOf(
            PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
            PlaybackException.ERROR_CODE_TIMEOUT,
        ).forEach { code -> assertEquals(true, isTransientSourceError(code), "code $code") }
        listOf(
            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
            PlaybackException.ERROR_CODE_IO_NO_PERMISSION,
            PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
            PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
        ).forEach { code -> assertEquals(false, isTransientSourceError(code), "code $code") }
    }

    @Test
    fun `a torrent stream is asked again three times in a row and then the error is shown`() {
        var state = SourceRetryState()
        repeat(TORRENT_SOURCE_RETRY_LIMIT) { attempt ->
            state = nextSourceRetry(state, positionMs = 600_000L)!!
            assertEquals(attempt + 1, state.count)
        }
        assertNull(nextSourceRetry(state, positionMs = 600_000L))
    }

    @Test
    fun `the retries count from zero again once the film played on`() {
        var state = SourceRetryState()
        repeat(TORRENT_SOURCE_RETRY_LIMIT) { state = nextSourceRetry(state, positionMs = 600_000L)!! }
        // Not far enough beyond the last failure: still the same run.
        assertNull(nextSourceRetry(state, positionMs = 600_000L + TORRENT_SOURCE_RETRY_RESET_MS))
        assertEquals(
            SourceRetryState(count = 1, lastPositionMs = 640_000L),
            nextSourceRetry(state, positionMs = 640_000L),
        )
    }

    @Test
    fun `the retries count from zero again after a jump back`() {
        var state = SourceRetryState()
        repeat(TORRENT_SOURCE_RETRY_LIMIT) { state = nextSourceRetry(state, positionMs = 600_000L)!! }
        assertEquals(SourceRetryState(count = 1, lastPositionMs = 60_000L), nextSourceRetry(state, positionMs = 60_000L))
    }

    @Test
    fun `a probed type only helps when it is another one`() {
        assertEquals("video/mp4", newStreamType(knownMimeType = null, probedMimeType = "video/mp4"))
        assertEquals("video/mp4", newStreamType(knownMimeType = "video/x-matroska", probedMimeType = "video/mp4"))
        assertNull(newStreamType(knownMimeType = "video/mp4", probedMimeType = "video/mp4"))
        assertNull(newStreamType(knownMimeType = "video/mp4", probedMimeType = null))
    }

    @Test
    fun `libmpv starts where the picture stopped or where playback was to start`() {
        val played = PlayerPlaybackSnapshot(positionMs = 90_000L, durationMs = 600_000L)
        assertEquals(played, libmpvStart(played, initialPositionMs = 30_000L))
        assertEquals(30_000L, libmpvStart(played = null, initialPositionMs = 30_000L)?.positionMs)
        assertNull(libmpvStart(played = null, initialPositionMs = null))
        assertNull(libmpvStart(played = null, initialPositionMs = 0L))
    }
}
