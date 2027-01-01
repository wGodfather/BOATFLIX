package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlayerBackgroundRulesTest {
    private fun pauses(
        isTv: Boolean = false,
        isTorrent: Boolean = false,
        isInPictureInPicture: Boolean = false,
        hasMediaControls: Boolean = true,
        isFinishing: Boolean = false,
    ) = pausesWhenHidden(isTv, isTorrent, isInPictureInPicture, hasMediaControls, isFinishing)

    @Test
    fun `a film does not play on behind the launcher of a TV`() {
        assertTrue(pauses(isTv = true))
    }

    @Test
    fun `a torrent pauses in the background and with the screen off`() {
        assertTrue(pauses(isTorrent = true))
        assertTrue(pauses(isTorrent = true, isInPictureInPicture = true))
    }

    @Test
    fun `other videos play on while something can control them`() {
        assertFalse(pauses())
        assertFalse(pauses(hasMediaControls = false, isInPictureInPicture = true))
        assertTrue(pauses(hasMediaControls = false))
        assertTrue(pauses(isFinishing = true))
    }

    @Test
    fun `only what the app paused continues on return`() {
        val pause = HiddenPause()
        assertFalse(pause.consume())

        pause.onHidden(wasPlaying = true)
        assertEquals(listOf(true, false), List(2) { pause.consume() })

        // Paused from the notification or by a call before the screen went away.
        pause.onHidden(wasPlaying = false)
        assertFalse(pause.consume())
    }
}
