package com.nuvio.android

import android.graphics.Color
import android.net.Uri
import android.util.Log
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.nuvio.app.MainActivity
import com.nuvio.app.features.player.PlatformPlayerSurface
import com.nuvio.app.features.player.PlayerPlaybackSnapshot
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Plays plain orange 10-bit clips with the default engine setting and checks that orange reaches the screen. Most
 * Android decoders do not handle 10-bit H.264 (and some tablets no 10-bit HEVC): the picture then has to come from
 * libmpv instead of staying black.
 */
@RunWith(AndroidJUnit4::class)
class TenBitVideoPictureTest {
    // Not a Compose test rule: that one drives the frame clock itself, and the player needs real time.
    @get:Rule val activityRule = ActivityScenarioRule(MainActivity::class.java)

    @Test fun tenBitH264ShowsAPicture() = showsPicture("orange-hi10p.mkv")

    @Test fun tenBitHevcShowsAPicture() = showsPicture("orange-main10.mkv")

    private fun showsPicture(asset: String) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val clip = File(instrumentation.targetContext.cacheDir, asset)
        instrumentation.context.assets.open(asset).use { input -> clip.outputStream().use(input::copyTo) }
        var snapshot = PlayerPlaybackSnapshot()
        var error: String? = null
        activityRule.scenario.onActivity { activity ->
            activity.setContent {
                PlatformPlayerSurface(
                    sourceUrl = Uri.fromFile(clip).toString(),
                    modifier = Modifier.fillMaxSize(),
                    playWhenReady = true,
                    onControllerReady = {},
                    onSnapshot = { snapshot = it },
                    onError = { error = it },
                )
            }
        }
        var pixel = Color.BLACK
        val deadline = System.currentTimeMillis() + 25_000L
        while (System.currentTimeMillis() < deadline && !pixel.isOrange()) {
            Thread.sleep(500L)
            val screen = instrumentation.uiAutomation.takeScreenshot() ?: continue
            pixel = screen.getPixel(screen.width / 2, screen.height / 2)
            screen.recycle()
        }
        Log.i("TenBitVideo", "$asset pixel=#${Integer.toHexString(pixel)} snapshot=$snapshot error=$error")
        assertTrue("$asset: centre pixel #${Integer.toHexString(pixel)}, error=$error, $snapshot", pixel.isOrange())
    }

    private fun Int.isOrange() =
        Color.red(this) in 190..255 && Color.green(this) in 80..150 && Color.blue(this) in 0..80
}
