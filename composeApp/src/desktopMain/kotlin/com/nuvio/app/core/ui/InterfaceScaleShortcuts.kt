package com.nuvio.app.core.ui

import java.awt.KeyEventDispatcher
import java.awt.KeyboardFocusManager
import java.awt.Window
import java.awt.event.InputEvent
import java.awt.event.KeyEvent

internal enum class InterfaceScaleCommand { Increase, Decrease, Reset }

/** Ctrl (Cmd on a Mac) with +, - or 0, as in a browser. Ctrl+Alt is AltGr and types characters on many keyboards. */
internal fun interfaceScaleCommand(keyCode: Int, keyChar: Char, modifiers: Int, isMac: Boolean): InterfaceScaleCommand? {
    val menuMask = if (isMac) InputEvent.META_DOWN_MASK else InputEvent.CTRL_DOWN_MASK
    if (modifiers and menuMask == 0) return null
    if (modifiers and (InputEvent.ALT_DOWN_MASK or InputEvent.ALT_GRAPH_DOWN_MASK) != 0) return null
    return when {
        keyCode == KeyEvent.VK_ADD || keyCode == KeyEvent.VK_PLUS || keyCode == KeyEvent.VK_EQUALS || keyChar == '+' ->
            InterfaceScaleCommand.Increase
        keyCode == KeyEvent.VK_SUBTRACT || keyCode == KeyEvent.VK_MINUS -> InterfaceScaleCommand.Decrease
        keyCode == KeyEvent.VK_0 || keyCode == KeyEvent.VK_NUMPAD0 -> InterfaceScaleCommand.Reset
        else -> null
    }
}

/** Returns what removes the shortcuts again. */
internal fun installInterfaceScaleShortcuts(window: Window): () -> Unit {
    val isMac = System.getProperty("os.name").orEmpty().contains("mac", ignoreCase = true)
    val focusManager = KeyboardFocusManager.getCurrentKeyboardFocusManager()
    val dispatcher = KeyEventDispatcher { event ->
        if (event.id != KeyEvent.KEY_PRESSED || focusManager.focusedWindow !== window) return@KeyEventDispatcher false
        when (interfaceScaleCommand(event.keyCode, event.keyChar, event.modifiersEx, isMac)) {
            InterfaceScaleCommand.Increase -> InterfaceScale.increase()
            InterfaceScaleCommand.Decrease -> InterfaceScale.decrease()
            InterfaceScaleCommand.Reset -> InterfaceScale.reset()
            null -> return@KeyEventDispatcher false
        }
        true
    }
    focusManager.addKeyEventDispatcher(dispatcher)
    return { focusManager.removeKeyEventDispatcher(dispatcher) }
}
