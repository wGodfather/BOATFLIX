package com.nuvio.app.features.p2p

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VerifiedTorrentKeeperTest {
    private val keeper = VerifiedTorrentKeeper(maxKept = 2, keepMillis = 1_000L)

    @Test fun `keeps the most recently verified torrents and returns the one that falls out`() {
        assertEquals(emptyList<String>(), keeper.keep("a", 0L))
        assertEquals(emptyList<String>(), keeper.keep("b", 10L))
        assertEquals(listOf("a"), keeper.keep("c", 20L))
        assertEquals(listOf("b", "c"), keeper.hashes)
        assertFalse("a" in keeper)
        assertTrue("b" in keeper && "c" in keeper)
    }

    @Test fun `a torrent verified again becomes the most recent one and its time starts over`() {
        keeper.keep("a", 0L)
        keeper.keep("b", 10L)
        assertEquals(emptyList<String>(), keeper.keep("a", 500L))
        assertEquals(listOf("b"), keeper.keep("c", 600L))
        assertEquals(emptyList<String>(), keeper.expire(1_499L))
        assertEquals(listOf("a"), keeper.expire(1_500L))
        assertEquals(listOf("c"), keeper.hashes)
    }

    @Test fun `each torrent expires when its own time is over`() {
        keeper.keep("a", 0L)
        keeper.keep("b", 400L)
        assertEquals(emptyList<String>(), keeper.expire(999L))
        assertEquals(listOf("a"), keeper.expire(1_000L))
        assertEquals(listOf("b"), keeper.hashes)
        assertEquals(listOf("b"), keeper.expire(5_000L))
        assertTrue(keeper.isEmpty)
        assertEquals(emptyList<String>(), keeper.expire(10_000L))
    }

    @Test fun `a torrent that stopped playing can be kept for a shorter time`() {
        keeper.keep("verified", 0L)
        keeper.keep("played", 0L, forMillis = 300L)
        assertEquals(listOf("played"), keeper.expire(300L))
        assertEquals(listOf("verified"), keeper.hashes)
    }

    @Test fun `releasing hands back everything and keeps nothing`() {
        keeper.keep("a", 0L)
        keeper.keep("b", 1L)
        assertEquals(listOf("a", "b"), keeper.releaseAll())
        assertTrue(keeper.isEmpty)
        assertFalse("a" in keeper)
        assertEquals(emptyList<String>(), keeper.releaseAll())
        assertEquals(emptyList<String>(), keeper.expire(10_000L))
    }

    @Test fun `by default the last three verified torrents are kept for three minutes`() {
        val defaults = VerifiedTorrentKeeper()
        listOf("a", "b", "c").forEach { assertEquals(emptyList<String>(), defaults.keep(it, 0L)) }
        assertEquals(listOf("a"), defaults.keep("d", 0L))
        assertEquals(emptyList<String>(), defaults.expire(179_999L))
        assertEquals(listOf("b", "c", "d"), defaults.expire(180_000L))
    }
}
