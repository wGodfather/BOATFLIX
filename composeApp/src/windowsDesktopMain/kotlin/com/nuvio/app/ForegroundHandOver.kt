package com.nuvio.app

import com.sun.jna.Function

private const val ASFW_ANY = -1

/**
 * Windows lets only the program the user has just started bring a window to the front. This passes
 * that right on, so the already running BOATFLIX can show itself instead of blinking in the taskbar.
 */
internal fun allowForegroundHandOver() {
    runCatching { Function.getFunction("user32", "AllowSetForegroundWindow").invokeInt(arrayOf<Any>(ASFW_ANY)) }
}
