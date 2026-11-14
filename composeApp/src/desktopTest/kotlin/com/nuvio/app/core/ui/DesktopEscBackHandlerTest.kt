package com.nuvio.app.core.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.NavigationEventInput
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals

class DesktopEscBackHandlerTest {
    @get:Rule val compose = createComposeRule()

    // Stands in for Compose Desktop's window input, which sends an unconsumed Esc here.
    private class EscInput : NavigationEventInput() {
        fun press() = dispatchOnBackCompleted()
    }

    @Test fun escReachesTheInnermostEnabledBackHandlerBeforeTheScreenBehindIt() {
        val dispatcher = NavigationEventDispatcher()
        val owner = object : NavigationEventDispatcherOwner {
            override val navigationEventDispatcher = dispatcher
        }
        val esc = EscInput().also { dispatcher.addInput(it) }
        val panelOpen = mutableStateOf(true)
        val calls = mutableListOf<String>()
        compose.setContent {
            CompositionLocalProvider(LocalNavigationEventDispatcherOwner.provides(owner)) {
                PlatformBackHandler(enabled = true) { calls += "screen" }
                PlatformBackHandler(enabled = panelOpen.value) {
                    calls += "panel"
                    panelOpen.value = false
                }
            }
        }

        compose.runOnIdle { esc.press() }
        compose.runOnIdle { esc.press() }
        compose.runOnIdle { assertEquals(listOf("panel", "screen"), calls) }
    }

    @Test fun escDoesNothingWhenNoHandlerIsEnabled() {
        val dispatcher = NavigationEventDispatcher()
        val owner = object : NavigationEventDispatcherOwner {
            override val navigationEventDispatcher = dispatcher
        }
        val esc = EscInput().also { dispatcher.addInput(it) }
        val calls = mutableListOf<String>()
        compose.setContent {
            CompositionLocalProvider(LocalNavigationEventDispatcherOwner.provides(owner)) {
                PlatformBackHandler(enabled = false) { calls += "root" }
            }
        }

        compose.runOnIdle { esc.press() }
        compose.runOnIdle { assertEquals(emptyList<String>(), calls) }
    }
}
