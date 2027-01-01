package com.nuvio.android

import android.content.Context
import android.graphics.Color
import android.net.Uri
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.nuvio.app.MainActivity
import com.nuvio.app.features.player.PlatformPlayerSurface
import com.nuvio.app.features.player.PlayerEngineController
import com.nuvio.app.features.player.PlayerPlaybackSnapshot
import java.io.File
import java.util.concurrent.atomic.AtomicReference
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A decoder that accepts a video and shows black frames gives no sign of it, so the viewer has to say so. The report
 * moves the video to the software player at once, the same kind of video starts there from then on, and the report
 * can be taken back.
 */
@RunWith(AndroidJUnit4::class)
class SoftwareVideoByReportTest {
    // Not a Compose test rule: that one drives the frame clock itself, and the player needs real time.
    @get:Rule val activityRule = ActivityScenarioRule(MainActivity::class.java)

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val memory
        get() = instrumentation.targetContext.getSharedPreferences("nuvio_software_video", Context.MODE_PRIVATE)
    private val controller = AtomicReference<PlayerEngineController?>()
    private val snapshot = AtomicReference(PlayerPlaybackSnapshot())
    private val error = AtomicReference<String?>()

    @Before @After fun forgetReports() {
        memory.edit().clear().commit()
    }

    @Test fun aReportedVideoKindPlaysInSoftwareUntilTheReportIsTakenBack() {
        val clip = File(instrumentation.targetContext.cacheDir, "interrupted.mkv")
        instrumentation.context.assets.open("interrupted.mkv").use { input -> clip.outputStream().use(input::copyTo) }

        show(clip, run = 1)
        awaitSoftwareVideo(false, "the device decoder plays first")
        activityRule.scenario.onActivity { controller.get()!!.setSoftwareVideo(true) }
        awaitSoftwareVideo(true, "the report moves the video to the software player")
        assertTrue("the video kind is remembered: ${memory.all}", memory.getBoolean("video/avc 8-bit", false))
        awaitPicture()

        show(clip, run = 2)
        awaitSoftwareVideo(true, "the same kind starts in the software player")
        awaitPicture()
        awaitPosition(3_000L, "the software player plays on")

        activityRule.scenario.onActivity { controller.get()!!.setSoftwareVideo(false) }
        awaitSoftwareVideo(false, "taking the report back returns to the device decoder")
        assertFalse("the video kind is forgotten: ${memory.all}", memory.contains("video/avc 8-bit"))
        snapshot.set(PlayerPlaybackSnapshot())
        awaitPosition(1L, "the device decoder plays")
        assertTrue("playback goes on where the viewer was: ${snapshot.get()}", snapshot.get().positionMs >= 3_000L)
    }

    /** The software player used to begin at zero here, and the saved position was overwritten. */
    @Test fun aRememberedVideoKindStartsAtTheSavedPosition() {
        memory.edit().putBoolean("video/avc 8-bit", true).commit()
        val clip = File(instrumentation.targetContext.cacheDir, "interrupted.mkv")
        instrumentation.context.assets.open("interrupted.mkv").use { input -> clip.outputStream().use(input::copyTo) }

        show(clip, run = 1, initialPositionMs = 6_000L)
        awaitSoftwareVideo(true, "the remembered kind starts in the software player")
        val deadline = System.currentTimeMillis() + 25_000L
        while (System.currentTimeMillis() < deadline && firstPlayedMs.get() == null) Thread.sleep(50L)

        assertTrue("started at ${firstPlayedMs.get()}, error=${error.get()}", (firstPlayedMs.get() ?: 0L) >= 4_500L)
        assertTrue("the start position was used", startHandled.get() == true)
    }

    private val firstPlayedMs = AtomicReference<Long?>()
    private val startHandled = AtomicReference<Boolean?>()

    private fun show(clip: File, run: Int, initialPositionMs: Long? = null) {
        controller.set(null)
        snapshot.set(PlayerPlaybackSnapshot())
        firstPlayedMs.set(null)
        activityRule.scenario.onActivity { activity ->
            activity.setContent {
                key(run) {
                    PlatformPlayerSurface(
                        sourceUrl = Uri.fromFile(clip).toString(),
                        modifier = Modifier.fillMaxSize(),
                        playWhenReady = true,
                        initialPositionMs = initialPositionMs,
                        initialPositionRequestKey = initialPositionMs?.let { "start:$it" },
                        onInitialPositionHandled = { _, handled -> startHandled.set(handled) },
                        onControllerReady = { controller.set(it) },
                        onSnapshot = {
                            snapshot.set(it)
                            if (it.isPlaying) firstPlayedMs.compareAndSet(null, it.positionMs)
                        },
                        onError = { error.set(it) },
                    )
                }
            }
        }
    }

    private fun awaitSoftwareVideo(expected: Boolean, what: String) {
        val deadline = System.currentTimeMillis() + 25_000L
        while (System.currentTimeMillis() < deadline && controller.get()?.softwareVideo != expected) Thread.sleep(200L)
        assertTrue(
            "$what: softwareVideo=${controller.get()?.softwareVideo}, error=${error.get()}, ${snapshot.get()}",
            controller.get()?.softwareVideo == expected,
        )
    }

    private fun awaitPosition(positionMs: Long, what: String) {
        val deadline = System.currentTimeMillis() + 25_000L
        while (System.currentTimeMillis() < deadline && snapshot.get().positionMs < positionMs) Thread.sleep(50L)
        assertTrue("$what: error=${error.get()}, ${snapshot.get()}", snapshot.get().positionMs >= positionMs)
    }

    private fun awaitPicture() {
        var pixel = Color.BLACK
        val deadline = System.currentTimeMillis() + 25_000L
        while (System.currentTimeMillis() < deadline && (pixel == Color.BLACK || snapshot.get().positionMs < 500L)) {
            Thread.sleep(500L)
            val screen = instrumentation.uiAutomation.takeScreenshot() ?: continue
            pixel = screen.getPixel(screen.width / 2, screen.height / 2)
            screen.recycle()
        }
        assertTrue(
            "a picture from the software player: pixel=#${Integer.toHexString(pixel)}, error=${error.get()}, ${snapshot.get()}",
            pixel != Color.BLACK && snapshot.get().positionMs >= 500L,
        )
    }
}
