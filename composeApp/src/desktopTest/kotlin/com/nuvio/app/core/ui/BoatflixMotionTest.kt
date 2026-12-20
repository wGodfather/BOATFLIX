package com.nuvio.app.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class BoatflixMotionTest {
    @get:Rule val compose = createComposeRule()

    @Test fun introEndsAndCanBeSkippedWithoutARecompositionEveryFrame() {
        val done = androidx.compose.runtime.mutableStateOf(false)
        val compositions = AtomicInteger()
        compose.mainClock.autoAdvance = false
        compose.setContent {
            androidx.compose.runtime.SideEffect { compositions.incrementAndGet() }
            if (!done.value) BoatflixIntro({ done.value = true })
        }
        compose.onNodeWithTag("boatflix_intro").assertExists()
        val before = compositions.get()
        compose.mainClock.advanceTimeBy(650)
        val introImage = compose.onNodeWithTag("boatflix_intro").captureToImage()
        File("build/motion-qa").mkdirs()
        org.jetbrains.skia.Image.makeFromBitmap(introImage.asSkiaBitmap()).use { image ->
            image.encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)?.use { data ->
                File("build/motion-qa/boatflix-intro.png").writeBytes(data.bytes)
            }
        }
        assertEquals("Intro progress must invalidate draw only", before, compositions.get())
        // The animation never waits for the sound device, so it ends on the frame clock alone:
        // still visible shortly before its end, gone right after it.
        compose.mainClock.advanceTimeBy(BoatflixIntroTiming.TotalMillis - 650L - 100L)
        compose.onNodeWithTag("boatflix_intro").assertExists()
        compose.mainClock.advanceTimeBy(200L)
        compose.onNodeWithTag("boatflix_intro").assertDoesNotExist()
        compose.runOnIdle { done.value = false }
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithTag("boatflix_intro").assertExists().performClick()
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithTag("boatflix_intro").assertDoesNotExist()
    }

    @Test fun cardOutlineIsCachedAcrossRepeatedDrawsAndInvalidatedForResize() {
        val builds = AtomicInteger()
        val shape = object : Shape {
            override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
                builds.incrementAndGet()
                return RoundedCornerShape(16.dp).createOutline(size, layoutDirection, density)
            }
        }
        val tick = mutableFloatStateOf(0f)
        val width = androidx.compose.runtime.mutableStateOf(220.dp)
        compose.setContent {
            Box(Modifier.size(width.value, 320.dp).testTag("card")
                .background(Color.DarkGray)
                .cardDepthVisual(shape, edgeStrength = 0f, sheenStrength = 35f)
                .drawWithContent { drawContent(); drawRect(Color.White, alpha = tick.floatValue) })
        }
        compose.onNodeWithTag("card").captureToImage()
        val initial = builds.get()
        repeat(24) { frame ->
            compose.runOnIdle { tick.floatValue = frame / 100f }
            compose.onNodeWithTag("card").captureToImage()
        }
        assertEquals("A scrolling/animated card must reuse its path", initial, builds.get())
        compose.runOnIdle { width.value = 250.dp }
        compose.onNodeWithTag("card").captureToImage()
        assertEquals(initial + 1, builds.get())
        File("build/motion-qa").mkdirs()
        File("build/motion-qa/card-cache.txt").writeText("PASS: 24 invalidated draws reused outline; resize rebuilt it once.\n")
    }
}
