package com.nuvio.app.features.player.desktop

import com.nuvio.app.features.player.AudioTrack
import java.io.File
import java.io.IOException
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NativePlayerControllerChoicesTest {
    private fun track(index: Int, language: String?) = AudioTrack(
        index = index,
        id = "${index + 1}",
        label = "Track",
        language = language,
        isSelected = false,
    )

    private fun NativePlayerController.attachForTest(
        sourceUrl: String = "https://video.example/film.mkv",
        headers: Map<String, String> = emptyMap(),
        onError: (String?) -> Unit = {},
    ) = attach(
        sourceUrl = sourceUrl,
        sourceHeaders = headers,
        playWhenReady = true,
        initialPositionMs = 0L,
        decoderPriority = 0,
        nvidiaRtxSuperResolutionEnabled = false,
        onError = onError,
    )

    private fun NativePlayerController.setHandle(value: Long) {
        javaClass.getDeclaredField("handle").also { it.isAccessible = true }.setLong(this, value)
    }

    @Test fun `the preferred audio language matches the code files use`() {
        val tracks = listOf(track(0, "eng"), track(1, "tur"), track(2, null))
        assertEquals(1, preferredAudioTrack(tracks, listOf("tr"))?.index)
        assertEquals(0, preferredAudioTrack(tracks, listOf("en"))?.index)
        assertEquals(1, preferredAudioTrack(tracks, listOf("de", "tr", "en"))?.index)
        assertEquals(1, preferredAudioTrack(tracks, listOf("tr-TR"))?.index)
        assertNull(preferredAudioTrack(tracks, listOf("fr")))
        assertNull(preferredAudioTrack(tracks, emptyList()))
    }

    @Test fun `an audio track picked in the panel reaches the part that remembers it`() {
        val sink = AtomicReference<NativePlayerEventSink>()
        val created = CountDownLatch(1)
        val events = Collections.synchronizedList(mutableListOf<Pair<String, Double>>())
        val controller = NativePlayerController(
            host = NativePlayerHost(),
            nativeCreate = { _, _, _, _, _, _, _, _, eventSink ->
                sink.set(eventSink)
                created.countDown()
                error("no native player in this test")
            },
            nativeDispose = {},
            isHostDisplayable = { true },
            resolveHostView = { 1L },
        )
        controller.setControlCallbacks(
            onAction = { true },
            onEvent = { type, value -> events.add(type to value) },
            onScrubChange = { true },
            onScrubFinished = { true },
        )
        controller.attachForTest()
        assertTrue(created.await(5, TimeUnit.SECONDS))

        sink.get().onPlayerEvent("chooseAudioTrack", 2.0)
        SwingUtilities.invokeAndWait {}
        assertEquals(listOf("selectAudioTrack" to 2.0), events.toList())
    }

    @Test fun `without a player window the error screen gets room and a text`() {
        val error = AtomicReference<String>()
        val reported = CountDownLatch(1)
        val controller = NativePlayerController(
            host = NativePlayerHost(),
            // An exception without a message used to clear the error instead of showing one.
            nativeCreate = { _, _, _, _, _, _, _, _, _ -> throw ExceptionInInitializerError() },
            nativeDispose = {},
            isHostDisplayable = { true },
            resolveHostView = { 1L },
        )
        assertFalse(controller.hasNoWindow)
        controller.attachForTest(onError = { message ->
            error.set(message)
            reported.countDown()
        })
        assertTrue(reported.await(5, TimeUnit.SECONDS))
        assertTrue(assertNotNull(error.get()).isNotBlank())
        assertTrue(controller.hasNoWindow)
    }

    @Test fun `mpv gets a downloaded subtitle as a local file`() {
        val shown = Collections.synchronizedList(mutableListOf<Pair<Long, String>>())
        val done = CountDownLatch(1)
        val asked = AtomicReference<Pair<String, Map<String, String>>>()
        val file = File.createTempFile("subtitle", ".srt")
        val controller = NativePlayerController(
            host = NativePlayerHost(),
            nativeDispose = {},
            nativeShowSubtitle = { handle, path ->
                shown += handle to path
                done.countDown()
            },
            downloadSubtitle = { url, headers ->
                asked.set(url to headers)
                file
            },
        )
        try {
            controller.attachForTest(headers = mapOf("Authorization" to "secret", "Referer" to "https://video.example/"))
            controller.setHandle(7L)
            controller.setSubtitleUri("https://subtitles.example/film.srt")
            assertTrue(done.await(5, TimeUnit.SECONDS))
            assertEquals(listOf(7L to file.absolutePath), shown.toList())
            assertEquals("https://subtitles.example/film.srt", asked.get().first)
            assertFalse("Authorization" in asked.get().second, "the login of the video source stays with its server")
        } finally {
            file.delete()
        }
    }

    @Test fun `a subtitle that arrives after another choice is dropped`() {
        val shown = Collections.synchronizedList(mutableListOf<String>())
        val slowStarted = CountDownLatch(1)
        val slowMayEnd = CountDownLatch(1)
        val secondShown = CountDownLatch(1)
        val controller = NativePlayerController(
            host = NativePlayerHost(),
            nativeDispose = {},
            nativeShowSubtitle = { _, path ->
                shown += File(path).name
                secondShown.countDown()
            },
            downloadSubtitle = { url, _ ->
                when {
                    url.endsWith("slow.srt") -> {
                        slowStarted.countDown()
                        slowMayEnd.await(5, TimeUnit.SECONDS)
                    }
                    url.endsWith("broken.srt") -> throw IOException("404")
                }
                File(url.substringAfterLast('/'))
            },
        )
        controller.setHandle(7L)
        controller.setSubtitleUri("https://subtitles.example/slow.srt")
        assertTrue(slowStarted.await(5, TimeUnit.SECONDS))
        controller.setSubtitleUri("https://subtitles.example/fast.srt")
        assertTrue(secondShown.await(5, TimeUnit.SECONDS))
        slowMayEnd.countDown()
        Thread.sleep(300)
        SwingUtilities.invokeAndWait {}
        assertEquals(listOf("fast.srt"), shown.toList())

        controller.setSubtitleUri("https://subtitles.example/broken.srt")
        Thread.sleep(300)
        SwingUtilities.invokeAndWait {}
        assertEquals(listOf("fast.srt"), shown.toList(), "a failed download leaves the subtitle that is on")
    }

    @Test fun `a subtitle file keeps a safe form of its name`() {
        assertEquals("Film.2020.tr.srt", subtitleFileName("https://x.example/a/Film.2020.tr.srt?token=1"))
        assertEquals("Film Türkçe.vtt", subtitleFileName("https://x.example/Film%20T%C3%BCrk%C3%A7e.VTT"))
        assertEquals("run.exe.srt", subtitleFileName("https://x.example/run.exe"))
        assertEquals("_.._.._etc_passwd.srt", subtitleFileName("https://x.example/%2F..%2F..%2Fetc%2Fpasswd"))
        assertEquals("subtitle.srt", subtitleFileName("https://x.example/"))
        assertEquals("subtitle.srt", subtitleFileName("not a url"))
    }
}
