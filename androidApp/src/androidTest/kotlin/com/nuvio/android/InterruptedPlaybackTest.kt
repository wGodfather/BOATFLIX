package com.nuvio.android

import android.util.Log
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.nuvio.app.MainActivity
import com.nuvio.app.features.player.AndroidLibmpvVideoOutput
import com.nuvio.app.features.player.PlatformPlayerSurface
import com.nuvio.app.features.player.PlayerPlaybackSnapshot
import com.nuvio.app.features.player.PlayerSettingsRepository
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The source breaks off halfway through a 20 s clip. With the default engine setting libmpv takes over from
 * ExoPlayer: it has to continue where the picture stopped, and to keep that place when the source stays dead.
 */
@RunWith(AndroidJUnit4::class)
class InterruptedPlaybackTest {
    // Not a Compose test rule: that one drives the frame clock itself, and the player needs real time.
    @get:Rule val activityRule = ActivityScenarioRule(MainActivity::class.java)

    // gpu-next aborts at random on the emulator: its GL driver reports a wrong size for compiled shaders.
    @Before fun useThePlainOutput() = setVideoOutput(AndroidLibmpvVideoOutput.Gpu)

    @After fun restoreTheOutput() = setVideoOutput(AndroidLibmpvVideoOutput.GpuNext)

    private fun setVideoOutput(output: AndroidLibmpvVideoOutput) {
        activityRule.scenario.onActivity { PlayerSettingsRepository.setAndroidLibmpvVideoOutput(output) }
    }

    @Test
    fun theOtherPlayerContinuesWhereThePictureStopped() = BreakingServer(clip(), servesLibmpv = true).use { server ->
        val snapshots = play(server.url)
        waitFor("the end of the clip") { snapshots.last().isEnded }

        val stoppedAt = snapshots.positionBeforeHandover()
        val continuedAt = snapshots.drop(snapshots.handoverIndex()).first { it.isPlaying }.positionMs
        Log.i("InterruptedPlayback", "stoppedAt=$stoppedAt continuedAt=$continuedAt")
        assertTrue("stopped at $stoppedAt, continued at $continuedAt", continuedAt >= stoppedAt - 1_500L)
    }

    @Test
    fun thePlaceIsKeptWhenTheSourceStaysDead() = BreakingServer(clip(), servesLibmpv = false).use { server ->
        val snapshots = play(server.url)
        waitFor("the playback error") { error != null }

        val stoppedAt = snapshots.positionBeforeHandover()
        Log.i("InterruptedPlayback", "stoppedAt=$stoppedAt kept=${snapshots.last()}")
        assertTrue("stopped at $stoppedAt, kept ${snapshots.last()}", snapshots.last().positionMs >= stoppedAt - 1_500L)
    }

    @Volatile private var error: String? = null
    @Volatile private var snapshotsBeforeLibmpv = -1

    private fun play(url: String): List<PlayerPlaybackSnapshot> {
        val snapshots = CopyOnWriteArrayList(listOf(PlayerPlaybackSnapshot()))
        var controllers = 0
        activityRule.scenario.onActivity { activity ->
            activity.setContent {
                PlatformPlayerSurface(
                    sourceUrl = url,
                    modifier = Modifier.fillMaxSize(),
                    playWhenReady = true,
                    onControllerReady = { if (++controllers == 2) snapshotsBeforeLibmpv = snapshots.size },
                    onSnapshot = { snapshots += it },
                    onError = { error = it },
                )
            }
        }
        return snapshots
    }

    private fun List<PlayerPlaybackSnapshot>.handoverIndex(): Int {
        assertTrue("libmpv never took over: ${last()}", snapshotsBeforeLibmpv > 0)
        return snapshotsBeforeLibmpv
    }

    private fun List<PlayerPlaybackSnapshot>.positionBeforeHandover(): Long {
        val position = take(handoverIndex()).maxOf { it.positionMs }
        assertTrue("ExoPlayer did not play far enough: $position", position > 3_000L)
        return position
    }

    private fun waitFor(what: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 60_000L
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return
            Thread.sleep(200L)
        }
        throw AssertionError("Timed out waiting for $what, error=$error")
    }

    private fun clip(): ByteArray =
        InstrumentationRegistry.getInstrumentation().context.assets.open("interrupted.mkv").use { it.readBytes() }
}

/**
 * Sends ExoPlayer the first half of the clip and the index at its end, and refuses the rest. libmpv, recognised by its
 * user agent, gets everything or nothing.
 */
private class BreakingServer(private val clip: ByteArray, private val servesLibmpv: Boolean) : AutoCloseable {
    private val socket = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
    val url = "http://127.0.0.1:${socket.localPort}/interrupted.mkv"

    init {
        thread(isDaemon = true) {
            while (!socket.isClosed) {
                val connection = runCatching { socket.accept() }.getOrNull() ?: break
                thread(isDaemon = true) { runCatching { connection.use(::answer) } }
            }
        }
    }

    private fun answer(connection: Socket) {
        val request = connection.getInputStream().bufferedReader().let { reader ->
            generateSequence { reader.readLine()?.takeIf(String::isNotEmpty) }.toList()
        }
        val start = request.firstOrNull { it.startsWith("Range:", ignoreCase = true) }
            ?.substringAfter("bytes=")?.substringBefore('-')?.trim()?.toIntOrNull() ?: 0
        val isLibmpv = request.any { it.startsWith("User-Agent:", ignoreCase = true) && "mpv" in it.lowercase() }
        Log.i("InterruptedPlayback", "request start=$start libmpv=$isLibmpv")
        val end = when {
            isLibmpv -> if (servesLibmpv) clip.size else 0
            start > clip.size * 9 / 10 -> clip.size
            else -> clip.size / 2
        }
        val output = connection.getOutputStream()
        if (end <= start) {
            output.write("HTTP/1.1 503 Service Unavailable\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
            return
        }
        output.write(
            (
                "HTTP/1.1 206 Partial Content\r\nContent-Type: video/x-matroska\r\nAccept-Ranges: bytes\r\n" +
                    "Content-Length: ${clip.size - start}\r\nContent-Range: bytes $start-${clip.size - 1}/${clip.size}\r\n" +
                    "Connection: close\r\n\r\n"
                ).toByteArray(),
        )
        output.write(clip, start, end - start)
        output.flush()
    }

    override fun close() = socket.close()
}
