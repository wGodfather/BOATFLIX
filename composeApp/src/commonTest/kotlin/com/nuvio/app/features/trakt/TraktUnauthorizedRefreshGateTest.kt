package com.nuvio.app.features.trakt

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TraktUnauthorizedRefreshGateTest {

    @Test
    fun `successful refresh allows one retry with the new token`() = runBlocking {
        var token: String? = "old"
        var refreshes = 0
        val gate = TraktUnauthorizedRefreshGate(
            currentAccessToken = { token },
            forceRefresh = {
                refreshes += 1
                token = "new"
                true
            },
        )

        assertTrue(gate.recover("old"))
        assertEquals("new", token)
        assertEquals(1, refreshes)
    }

    @Test
    fun `definitive refresh rejection leaves no credentials and stops further refreshes`() = runBlocking {
        var token: String? = "old"
        var refreshes = 0
        val gate = TraktUnauthorizedRefreshGate(
            currentAccessToken = { token },
            forceRefresh = {
                refreshes += 1
                // TraktAuthRepository clears the credentials when Trakt answers 400.
                token = null
                false
            },
        )

        assertFalse(gate.recover("old"))
        assertNull(token)
        assertFalse(gate.recover("old"))
        assertEquals(1, refreshes)
    }

    @Test
    fun `transient refresh failure keeps credentials and is not repeated within the cooldown`() = runBlocking {
        var now = 1_000L
        var refreshes = 0
        val gate = TraktUnauthorizedRefreshGate(
            currentAccessToken = { "old" },
            forceRefresh = {
                refreshes += 1
                false
            },
            nowEpochMs = { now },
            failureCooldownMs = 30_000L,
        )

        assertFalse(gate.recover("old"))
        now += 10_000L
        assertFalse(gate.recover("old"))
        assertEquals(1, refreshes)

        now += 30_000L
        assertFalse(gate.recover("old"))
        assertEquals(2, refreshes)
    }

    @Test
    fun `concurrent 401s trigger one refresh and all retry`() = runBlocking {
        var token: String? = "old"
        var refreshes = 0
        val refreshStarted = CompletableDeferred<Unit>()
        val releaseRefresh = CompletableDeferred<Unit>()
        val gate = TraktUnauthorizedRefreshGate(
            currentAccessToken = { token },
            forceRefresh = {
                refreshes += 1
                refreshStarted.complete(Unit)
                releaseRefresh.await()
                token = "new"
                true
            },
        )

        val first = async { gate.recover("old") }
        refreshStarted.await()
        val others = List(4) { async { gate.recover("old") } }
        yield()
        releaseRefresh.complete(Unit)

        assertTrue(first.await())
        assertTrue(others.awaitAll().all { it })
        assertEquals(1, refreshes)
    }

    @Test
    fun `concurrent 401s after a transient failure do not storm the token endpoint`() = runBlocking {
        var refreshes = 0
        val refreshStarted = CompletableDeferred<Unit>()
        val releaseRefresh = CompletableDeferred<Unit>()
        val gate = TraktUnauthorizedRefreshGate(
            currentAccessToken = { "old" },
            forceRefresh = {
                refreshes += 1
                refreshStarted.complete(Unit)
                releaseRefresh.await()
                false
            },
            nowEpochMs = { 1_000L },
        )

        val first = async { gate.recover("old") }
        refreshStarted.await()
        val others = List(4) { async { gate.recover("old") } }
        yield()
        releaseRefresh.complete(Unit)

        assertFalse(first.await())
        assertTrue(others.awaitAll().none { it })
        assertEquals(1, refreshes)
    }

    @Test
    fun `bearer token is read case-insensitively from the rejected headers`() {
        assertEquals("abc", traktBearerToken(mapOf("authorization" to "Bearer abc")))
        assertNull(traktBearerToken(mapOf("trakt-api-key" to "id")))
    }
}
