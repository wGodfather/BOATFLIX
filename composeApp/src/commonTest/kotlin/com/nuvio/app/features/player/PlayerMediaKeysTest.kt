package com.nuvio.app.features.player

import androidx.compose.ui.input.key.Key
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PlayerMediaKeysTest {
    @Test
    fun `media keys map to player actions`() {
        assertEquals(PlayerMediaKeyAction.TogglePlayback, playerMediaKeyAction(Key.MediaPlayPause))
        assertEquals(PlayerMediaKeyAction.Play, playerMediaKeyAction(Key.MediaPlay))
        assertEquals(PlayerMediaKeyAction.Pause, playerMediaKeyAction(Key.MediaPause))
        assertEquals(PlayerMediaKeyAction.Stop, playerMediaKeyAction(Key.MediaStop))
        assertEquals(PlayerMediaKeyAction.FastForward, playerMediaKeyAction(Key.MediaFastForward))
        assertEquals(PlayerMediaKeyAction.Rewind, playerMediaKeyAction(Key.MediaRewind))
    }

    @Test
    fun `other keys are not media actions`() {
        assertNull(playerMediaKeyAction(Key.DirectionLeft))
        assertNull(playerMediaKeyAction(Key.DirectionCenter))
        assertNull(playerMediaKeyAction(Key.Back))
        assertNull(playerMediaKeyAction(Key.Spacebar))
    }

    @Test
    fun `play state keys resolve against the current state`() {
        assertEquals(false, PlayerMediaKeyAction.TogglePlayback.targetIsPlaying(isPlaying = true))
        assertEquals(true, PlayerMediaKeyAction.TogglePlayback.targetIsPlaying(isPlaying = false))
        assertEquals(true, PlayerMediaKeyAction.Play.targetIsPlaying(isPlaying = true))
        assertEquals(true, PlayerMediaKeyAction.Play.targetIsPlaying(isPlaying = false))
        assertEquals(false, PlayerMediaKeyAction.Pause.targetIsPlaying(isPlaying = true))
        assertEquals(false, PlayerMediaKeyAction.Stop.targetIsPlaying(isPlaying = true))
        assertNull(PlayerMediaKeyAction.FastForward.targetIsPlaying(isPlaying = true))
        assertNull(PlayerMediaKeyAction.Rewind.targetIsPlaying(isPlaying = false))
    }

    @Test
    fun `seek keys use the held key acceleration`() {
        assertEquals(10_000L, PlayerMediaKeyAction.FastForward.seekOffsetMs(0))
        assertEquals(-10_000L, PlayerMediaKeyAction.Rewind.seekOffsetMs(0))
        assertEquals(20_000L, PlayerMediaKeyAction.FastForward.seekOffsetMs(20))
        assertEquals(-30_000L, PlayerMediaKeyAction.Rewind.seekOffsetMs(60))
        assertNull(PlayerMediaKeyAction.TogglePlayback.seekOffsetMs(0))
        assertNull(PlayerMediaKeyAction.Stop.seekOffsetMs(5))
    }
}
