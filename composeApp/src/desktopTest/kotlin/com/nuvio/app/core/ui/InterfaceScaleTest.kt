package com.nuvio.app.core.ui

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import com.nuvio.app.core.storage.DesktopStorage
import org.junit.Assume.assumeTrue
import org.junit.Rule
import java.awt.event.InputEvent
import java.awt.event.KeyEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class InterfaceScaleTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun aStoredSizeIsKeptInsideItsRange() {
        assertEquals(100, normalizedInterfaceScale(null))
        assertEquals(120, normalizedInterfaceScale(120))
        assertEquals(120, normalizedInterfaceScale(118))
        assertEquals(80, normalizedInterfaceScale(-5))
        assertEquals(150, normalizedInterfaceScale(1_000))
    }

    @Test
    fun theSizeIsRememberedAndStopsAtItsEnds() {
        // Writes a setting, so it only runs on the test data directory.
        assumeTrue(System.getProperty(DesktopStorage.DATA_DIR_PROPERTY) != null)
        try {
            InterfaceScale.reset()
            InterfaceScale.increase()
            assertEquals(110, InterfaceScale.percent.value)
            assertEquals(110, InterfaceScaleStorage.loadPercent())

            repeat(20) { InterfaceScale.increase() }
            assertEquals(MAX_INTERFACE_SCALE_PERCENT, InterfaceScale.percent.value)
            repeat(20) { InterfaceScale.decrease() }
            assertEquals(MIN_INTERFACE_SCALE_PERCENT, InterfaceScale.percent.value)
        } finally {
            InterfaceScale.reset()
        }
    }

    @Test
    fun theShortcutsAreThoseOfABrowser() {
        fun command(keyCode: Int, keyChar: Char = KeyEvent.CHAR_UNDEFINED, modifiers: Int = InputEvent.CTRL_DOWN_MASK) =
            interfaceScaleCommand(keyCode, keyChar, modifiers, isMac = false)

        assertEquals(InterfaceScaleCommand.Increase, command(KeyEvent.VK_ADD))
        assertEquals(InterfaceScaleCommand.Increase, command(KeyEvent.VK_EQUALS))
        // Turkish Q keyboard: + is Shift+4.
        assertEquals(
            InterfaceScaleCommand.Increase,
            command(KeyEvent.VK_4, '+', InputEvent.CTRL_DOWN_MASK or InputEvent.SHIFT_DOWN_MASK),
        )
        assertEquals(InterfaceScaleCommand.Decrease, command(KeyEvent.VK_MINUS))
        assertEquals(InterfaceScaleCommand.Reset, command(KeyEvent.VK_0))
        assertEquals(InterfaceScaleCommand.Reset, command(KeyEvent.VK_NUMPAD0))

        assertNull(command(KeyEvent.VK_ADD, modifiers = 0))
        // AltGr+0 types "}" on a Turkish keyboard.
        assertNull(command(KeyEvent.VK_0, modifiers = InputEvent.CTRL_DOWN_MASK or InputEvent.ALT_DOWN_MASK))
        assertNull(command(KeyEvent.VK_F))
    }

    @Test
    fun theWholeInterfaceGrowsButThePlayerPanelKeepsItsSize() {
        var outside = 0f
        var inside = 0f
        var playerPanel = 0f
        compose.setContent {
            outside = LocalDensity.current.density
            NuvioTheme(desktopUiScale = 1.5f) {
                inside = LocalDensity.current.density
                playerPanel = LocalNuvioPlatformDensity.current.density
            }
        }
        compose.runOnIdle {
            assertEquals(outside * 1.5f, inside, 0.001f)
            assertEquals(outside, playerPanel, 0.001f)
        }
    }
}
