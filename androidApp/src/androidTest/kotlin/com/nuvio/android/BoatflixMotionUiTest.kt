package com.nuvio.android

import android.os.Handler
import android.os.Looper
import android.view.FrameMetrics
import android.view.Window
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nuvio.app.MainActivity
import com.nuvio.app.core.ui.BoatflixIntro
import com.nuvio.app.core.ui.cardDepthVisual
import java.io.File
import java.util.Collections
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BoatflixMotionUiTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun brandSequenceCompletesAndSkipRemovesTheOverlay() {
        compose.mainClock.autoAdvance = false
        val finished = mutableStateOf(false)
        compose.activityRule.scenario.onActivity { activity -> activity.setContent {
            if (!finished.value) BoatflixIntro({ finished.value = true })
        } }
        compose.onNodeWithTag("boatflix_intro").assertExists()
        val output = File(compose.activity.getExternalFilesDir(null), "fork-ui-qa").apply { mkdirs() }
        var previous = 0L
        for (moment in listOf(160L, 600L, 1040L, 1500L, 1880L, 2200L)) {
            compose.mainClock.advanceTimeBy(moment - previous)
            previous = moment
            compose.waitForIdle()
            val bitmap = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
            val name = if (moment == 1500L) "boatflix-intro.png" else "boatflix-intro-$moment.png"
            File(output, name).outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        }
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithTag("boatflix_intro").assertDoesNotExist()
        compose.runOnIdle { finished.value = false }
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithTag("boatflix_intro").assertExists().performClick()
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithTag("boatflix_intro").assertDoesNotExist()
    }

    @Test fun measureRenderedScrollingFramesWithCachedCardEffects() {
        compose.mainClock.autoAdvance = true
        val samples = Collections.synchronizedList(mutableListOf<Long>())
        val listener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
            samples.add(metrics.getMetric(FrameMetrics.TOTAL_DURATION))
        }
        val finished = java.util.concurrent.atomic.AtomicBoolean(false)
        compose.activityRule.scenario.onActivity { activity ->
            activity.window.addOnFrameMetricsAvailableListener(listener, Handler(Looper.getMainLooper()))
            activity.setContent {
                val state = rememberLazyListState()
                LazyColumn(Modifier.fillMaxSize().testTag("motion_scroll"), state = state) {
                    items(120, key = { it }) { index ->
                        Box(Modifier.fillMaxWidth().height(140.dp)
                            .background(if (index % 2 == 0) Color.DarkGray else Color.Black)
                            .cardDepthVisual(RoundedCornerShape(16.dp), 15f, 30f))
                    }
                }
                LaunchedEffect(Unit) {
                    repeat(8) { state.animateScrollToItem(if (it % 2 == 0) 45 else 0) }
                    finished.set(true)
                }
            }
        }
        try {
            compose.waitUntil(30_000) { finished.get() }
        } finally {
            compose.activityRule.scenario.onActivity { it.window.removeOnFrameMetricsAvailableListener(listener) }
        }
        val values = synchronized(samples) { samples.filter { it > 0 }.sorted() }
        assertTrue("Window must report real rendered frames", values.size >= 5)
        @Suppress("DEPRECATION") val hz = compose.activity.windowManager.defaultDisplay.refreshRate
        val report = JSONObject().apply {
            put("scope", "Android emulator debug instrumentation; not a physical-device FPS guarantee")
            put("samples", values.size)
            put("displayHz", hz)
            put("p50TotalFrameMs", values[values.size / 2] / 1_000_000.0)
            put("p95TotalFrameMs", values[(values.size * 0.95).toInt().coerceAtMost(values.lastIndex)] / 1_000_000.0)
            put("framesOver16_67ms", values.count { it > 16_666_667 })
            put("framesOver8_33ms", values.count { it > 8_333_333 })
        }
        val output = File(compose.activity.getExternalFilesDir(null), "fork-ui-qa").apply { mkdirs() }
        File(output, "frame-timings.json").writeText(report.toString(2))
    }
}
