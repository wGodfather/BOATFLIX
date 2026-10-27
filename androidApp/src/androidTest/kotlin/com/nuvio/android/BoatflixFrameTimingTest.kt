package com.nuvio.android

import android.os.Handler
import android.os.HandlerThread
import android.view.FrameMetrics
import android.view.Window
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nuvio.app.MainActivity
import com.nuvio.app.core.ui.cardDepthVisual
import java.io.File
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.delay
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** No Compose test rule: animations use the normal Android frame clock. */
@RunWith(AndroidJUnit4::class)
class BoatflixFrameTimingTest {
    @Test fun measureNormalWindowScrollingWithCachedCardEffects() {
        val samples = Collections.synchronizedList(mutableListOf<LongArray>())
        val finished = CountDownLatch(1)
        val metricsThread = HandlerThread("boatflix-qa-frame-metrics").apply { start() }
        val droppedReports = AtomicLong(0)
        val fields = linkedMapOf("total" to FrameMetrics.TOTAL_DURATION,
            "draw" to FrameMetrics.DRAW_DURATION, "layout" to FrameMetrics.LAYOUT_MEASURE_DURATION,
            "animation" to FrameMetrics.ANIMATION_DURATION, "sync" to FrameMetrics.SYNC_DURATION,
            "commands" to FrameMetrics.COMMAND_ISSUE_DURATION, "swap" to FrameMetrics.SWAP_BUFFERS_DURATION)
        val listener = Window.OnFrameMetricsAvailableListener { _, metrics, dropped ->
            droppedReports.addAndGet(dropped.toLong())
            samples.add((fields.values.map { metrics.getMetric(it) } + listOf(
                metrics.getMetric(FrameMetrics.INTENDED_VSYNC_TIMESTAMP),
                metrics.getMetric(FrameMetrics.VSYNC_TIMESTAMP),
                if (android.os.Build.VERSION.SDK_INT >= 31) metrics.getMetric(FrameMetrics.DEADLINE) else -1L,
            )).toLongArray())
        }
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    activity.window.addOnFrameMetricsAvailableListener(listener, Handler(metricsThread.looper))
                    activity.setContent {
                        val state = rememberLazyListState()
                        LazyColumn(Modifier.fillMaxSize(), state = state) {
                            items(120, key = { it }) { index ->
                                Box(Modifier.fillMaxWidth().height(140.dp)
                                    .background(if (index % 2 == 0) Color.DarkGray else Color.Black)
                                    .cardDepthVisual(RoundedCornerShape(16.dp), 15f, 30f))
                            }
                        }
                        LaunchedEffect(Unit) {
                            delay(700) // Warm up the real surface before recording steady scroll.
                            samples.clear()
                            droppedReports.set(0)
                            repeat(8) { state.animateScrollToItem(if (it % 2 == 0) 45 else 0) }
                            finished.countDown()
                        }
                    }
                }
                assertTrue("Normal-clock scrolling did not complete", finished.await(45, TimeUnit.SECONDS))
                scenario.onActivity { activity ->
                    activity.window.removeOnFrameMetricsAvailableListener(listener)
                    val rows = synchronized(samples) { samples.toList() }
                    val values = rows.map { it[0] }.filter { it > 0 }.sorted()
                    assertTrue("Window must report rendered frames", values.size >= 5)
                    @Suppress("DEPRECATION") val hz = activity.windowManager.defaultDisplay.refreshRate
                    val report = JSONObject().apply {
                        put("scope", "Normal Android Choreographer clock, emulator debug instrumentation; not physical-device FPS")
                        put("samples", values.size)
                        put("displayHz", hz)
                        put("droppedMetricReports", droppedReports.get())
                        // Pipeline duration is not an inverse-FPS measurement. Keep
                        // frame-start cadence separate from TOTAL_DURATION.
                        val timestamps = rows.map { it[fields.size + 1] }.filter { it > 0 }.distinct().sorted()
                        val intervals = timestamps.zipWithNext { a, b -> b - a }.filter { it > 0 }.sorted()
                        if (intervals.isNotEmpty()) {
                            put("p50VsyncIntervalMs", intervals[intervals.size / 2] / 1_000_000.0)
                            put("p95VsyncIntervalMs", intervals[(intervals.size * .95).toInt().coerceAtMost(intervals.lastIndex)] / 1_000_000.0)
                            put("observedFrameStartRate", (timestamps.size - 1) * 1_000_000_000.0 / (timestamps.last() - timestamps.first()))
                            put("cadenceScope", "App frame-start timestamps; not compositor presentation or physical-device FPS")
                        }
                        val withDeadline = rows.filter { it[fields.size + 2] > 0 }
                        put("framesWithDeadline", withDeadline.size)
                        put("framesOverReportedDeadline", withDeadline.count { it[0] >= it[fields.size + 2] })
                        put("p50TotalFrameMs", values[values.size / 2] / 1_000_000.0)
                        put("p95TotalFrameMs", values[(values.size * 0.95).toInt().coerceAtMost(values.lastIndex)] / 1_000_000.0)
                        put("framesOver16_67ms", values.count { it > 16_666_667 })
                        put("framesOver8_33ms", values.count { it > 8_333_333 })
                        fields.keys.forEachIndexed { index, name ->
                            val phase = rows.map { it[index] }.filter { it >= 0 }.sorted()
                            if (phase.isNotEmpty()) put(name + "P50Ms", phase[phase.size / 2] / 1_000_000.0)
                        }
                    }
                    val output = File(activity.getExternalFilesDir(null), "fork-ui-qa").apply { mkdirs() }
                    File(output, "frame-timings.json").writeText(report.toString(2))
                    File(output, "frame-samples.json").writeText(JSONObject().apply {
                        put("columns", org.json.JSONArray(fields.keys.toList() + listOf("intendedVsync", "vsync", "deadline")))
                        put("rows", org.json.JSONArray(rows.map { org.json.JSONArray(it.toList()) }))
                    }.toString())
                }
            }
        } finally { metricsThread.quitSafely() }
    }
}
