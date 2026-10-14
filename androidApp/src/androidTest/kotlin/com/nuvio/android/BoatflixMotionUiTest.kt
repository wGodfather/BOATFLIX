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
        // The reveal starts after asynchronous audio preparation, which is bounded
        // at 1.5 s. The test clock can run ahead of real MediaPlayer preparation.
        // From the initial 2.2 s, allow the remaining preparation + full reveal,
        // and stop advancing as soon as the actual completion callback arrives.
        compose.mainClock.advanceTimeUntil(timeoutMillis = 2300) { finished.value }
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithTag("boatflix_intro").assertDoesNotExist()
        compose.runOnIdle { finished.value = false }
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithTag("boatflix_intro").assertExists().performClick()
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithTag("boatflix_intro").assertDoesNotExist()
    }

}
