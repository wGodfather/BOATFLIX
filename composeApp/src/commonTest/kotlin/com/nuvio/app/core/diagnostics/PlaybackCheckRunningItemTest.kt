package com.nuvio.app.core.diagnostics

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PlaybackCheckRunningItemTest {
    @Test
    fun theRunningLineNamesTheCheckAfterTheLastResult() {
        assertEquals(PlaybackCheckItem.Engine, runningPlaybackCheckItem(lastDone = null, checksEngine = true))
        assertEquals(PlaybackCheckItem.Internet, runningPlaybackCheckItem(PlaybackCheckItem.Engine, checksEngine = true))
        assertEquals(PlaybackCheckItem.Storage, runningPlaybackCheckItem(PlaybackCheckItem.TorrentNetwork, checksEngine = true))
        assertNull(runningPlaybackCheckItem(PlaybackCheckItem.Storage, checksEngine = true))
    }

    @Test
    fun anEngineThatIsNotCheckedIsNotNamed() {
        assertEquals(PlaybackCheckItem.Internet, runningPlaybackCheckItem(lastDone = null, checksEngine = false))
    }
}
