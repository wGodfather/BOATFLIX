package com.nuvio.app

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AppIntroPreloadTest {
    @get:Rule val compose = createComposeRule()

    @OptIn(ExperimentalTestApi::class)
    @Test fun contentHeldBehindTheIntroStartsButIsNotPlacedDrawnOrGivenKeys() {
        val held = mutableStateOf(true)
        val starts = AtomicInteger()
        val draws = AtomicInteger()
        val keys = AtomicInteger()
        val placed = AtomicBoolean(false)
        val focus = FocusRequester()
        compose.setContent {
            Box(Modifier.fillMaxSize().heldBehindIntro(held.value)) {
                LaunchedEffect(Unit) { starts.incrementAndGet() }
                Box(
                    Modifier
                        .size(40.dp)
                        .onPlaced { placed.set(true) }
                        .drawBehind { draws.incrementAndGet() }
                        .focusRequester(focus)
                        .onKeyEvent {
                            if (it.type == KeyEventType.KeyDown) keys.incrementAndGet()
                            true
                        }
                        .focusable(),
                )
            }
        }

        compose.waitForIdle()
        assertEquals(1, starts.get(), "Held content must already start its loading work")
        assertFalse(placed.get(), "Held content must not be placed")
        assertEquals(0, draws.get(), "Held content must not be drawn")
        compose.runOnIdle { runCatching { focus.requestFocus() } }
        compose.onRoot().performKeyInput { pressKey(Key.Escape) }
        compose.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        compose.runOnIdle { assertEquals(0, keys.get(), "Keys must not reach content behind the intro") }

        compose.runOnIdle { held.value = false }
        compose.waitForIdle()
        assertEquals(1, starts.get(), "Releasing the content must not restart it")
        assertTrue(placed.get())
        assertTrue(draws.get() > 0)
        compose.runOnIdle { focus.requestFocus() }
        compose.onRoot().performKeyInput { pressKey(Key.Escape) }
        compose.runOnIdle { assertEquals(1, keys.get()) }
    }
}
