package com.nuvio.app.core.diagnostics

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class PlaybackCheckTest {
    private class FakeProbe(
        val engine: () -> String? = { "engine" },
        val trackers: Pair<Int, Int> = 3 to 4,
        val free: Long = 100L * 1024 * 1024 * 1024,
    ) : PlaybackCheckProbe {
        override suspend fun startEngine(): String? = engine()
        override suspend fun reachableTrackers(): Pair<Int, Int> = trackers
        override suspend fun freeStorageBytes(): Long = free
    }

    private suspend fun check(probe: PlaybackCheckProbe, internet: suspend () -> Int = { 401 }): List<PlaybackCheckResult> =
        buildList { runPlaybackCheck(probe, internet) { add(it) } }

    @Test
    fun `everything fine is four good lines and an answer without a key still proves the connection`() = runTest {
        val results = check(FakeProbe())
        assertEquals(PlaybackCheckItem.entries.toList(), results.map { it.item })
        assertTrue(results.all { it.status == PlaybackCheckStatus.Ok })
    }

    @Test
    fun `an engine that cannot start is reported with its reason and the other checks still run`() = runTest {
        val results = check(FakeProbe(engine = { error("Access is denied") }))
        assertEquals(PlaybackCheckResult(PlaybackCheckItem.Engine, PlaybackCheckStatus.Failed, "Access is denied"), results.first())
        assertEquals(4, results.size)
    }

    @Test
    fun `an engine that is not checked on this platform leaves no line`() = runTest {
        assertFalse(check(FakeProbe(engine = { null })).any { it.item == PlaybackCheckItem.Engine })
    }

    @Test
    fun `an engine held up by the network works but is worth a warning`() {
        assertEquals(PlaybackCheckResult(PlaybackCheckItem.Engine, PlaybackCheckStatus.Ok, "engine, 0.4 s"), engineResult("engine", 450))
        assertEquals(PlaybackCheckResult(PlaybackCheckItem.Engine, PlaybackCheckStatus.Warning, "engine, 45.3 s"), engineResult("engine", 45_374))
    }

    @Test
    fun `no internet is a failure`() = runTest {
        val result = check(FakeProbe(), internet = { error("offline") }).single { it.item == PlaybackCheckItem.Internet }
        assertEquals(PlaybackCheckStatus.Failed, result.status)
    }

    @Test
    fun `one silent tracker is ordinary and silence of all of them is a failure`() {
        assertEquals(PlaybackCheckStatus.Ok, torrentNetworkResult(1 to 4).status)
        assertEquals(PlaybackCheckStatus.Failed, torrentNetworkResult(0 to 4).status)
    }

    @Test
    fun `little free space warns and unknown free space says nothing`() {
        assertEquals(PlaybackCheckStatus.Warning, storageResult(1L * 1024 * 1024 * 1024)?.status)
        assertEquals(PlaybackCheckStatus.Ok, storageResult(PLAYBACK_CHECK_LOW_STORAGE_BYTES)?.status)
        assertEquals(null, storageResult(-1L))
    }

    @Test
    fun `the tracker request follows BEP 15 and only its own answer counts`() {
        val request = udpTrackerConnectRequest(0x01020304)
        assertEquals("00000417271019800000000001020304", request.joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') })
        val answer = ByteArray(16).also { it[4] = 1; it[5] = 2; it[6] = 3; it[7] = 4 }
        assertTrue(isUdpTrackerConnectAnswer(answer, 16, 0x01020304))
        assertFalse(isUdpTrackerConnectAnswer(answer, 16, 0x01020305))
        assertFalse(isUdpTrackerConnectAnswer(answer, 8, 0x01020304))
        assertFalse(isUdpTrackerConnectAnswer(answer.copyOf().also { it[3] = 3 }, 16, 0x01020304))
    }
}
