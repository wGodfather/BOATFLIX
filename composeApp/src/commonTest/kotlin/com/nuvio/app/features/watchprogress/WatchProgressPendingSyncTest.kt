package com.nuvio.app.features.watchprogress

import com.nuvio.app.features.watching.sync.ProgressDeltaEvent
import com.nuvio.app.features.watching.sync.ProgressSyncAdapter
import com.nuvio.app.features.watching.sync.ProgressSyncRecord
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WatchProgressPendingSyncTest {
    @Test
    fun `failed push is pushed by the flush after a later pull and clears dirty`() = runBlocking {
        val server = FakeProgressSyncAdapter()
        val device = FakeDevice(server)
        val entry = entry(progressKey = "movie", lastUpdatedEpochMs = 1_000L, lastPositionMs = 400L)

        server.online = false
        device.write(entry)

        assertEquals(setOf("movie"), device.dirtyKeys)
        assertTrue(server.rows.isEmpty())

        server.online = true
        device.pull()

        assertEquals(entry, device.entries["movie"])
        assertEquals(setOf("movie"), device.dirtyKeys)

        device.flush()

        assertEquals(400L, server.rows.getValue("movie").position)
        assertTrue(device.dirtyKeys.isEmpty())
        assertTrue(device.flushFailures.isEmpty())

        val pushCallsAfterFlush = server.pushCalls
        device.flush()

        assertEquals(pushCallsAfterFlush, server.pushCalls)
    }

    @Test
    fun `failed delete is not resurrected by a pull and is deleted by the flush`() = runBlocking {
        val server = FakeProgressSyncAdapter()
        val device = FakeDevice(server)
        device.write(entry(progressKey = "movie", lastUpdatedEpochMs = 1_000L))
        assertTrue("movie" in server.rows)

        server.online = false
        device.delete(progressKey = "movie", nowEpochMs = 2_000L)

        assertEquals(mapOf("movie" to 2_000L), device.pendingDeletes)
        assertTrue("movie" in server.rows)

        server.online = true
        device.pull()

        assertFalse("movie" in device.entries)
        assertEquals(setOf("movie"), device.pendingDeletes.keys)

        device.flush()

        assertFalse("movie" in server.rows)
        assertTrue(device.pendingDeletes.isEmpty())

        device.pull()

        assertFalse("movie" in device.entries)
    }

    @Test
    fun `write after a failed delete cancels the pending delete`() = runBlocking {
        val server = FakeProgressSyncAdapter()
        val device = FakeDevice(server)
        device.write(entry(progressKey = "movie", lastUpdatedEpochMs = 1_000L, lastPositionMs = 100L))

        server.online = false
        device.delete(progressKey = "movie", nowEpochMs = 2_000L)
        device.write(entry(progressKey = "movie", lastUpdatedEpochMs = 3_000L, lastPositionMs = 700L))

        assertTrue(device.pendingDeletes.isEmpty())

        server.online = true
        device.pull()
        device.flush()

        assertEquals(700L, device.entries.getValue("movie").lastPositionMs)
        assertEquals(700L, server.rows.getValue("movie").position)
        assertEquals(1, server.deleteCalls)
    }

    @Test
    fun `stored entry wins over a pending delete of the same key`() {
        val decoded = WatchProgressCodec.decodePayload(
            WatchProgressCodec.encodePayload(
                entries = listOf(entry(progressKey = "kept")),
                lastSuccessfulPushEpochMs = 0L,
                deltaCursorEventId = 0L,
                deltaInitialized = false,
                pendingDeleteKeys = mapOf("kept" to 5L, "deleted" to 6L),
            ),
        )

        assertEquals(mapOf("deleted" to 6L), decoded.pendingDeleteKeys)
    }

    @Test
    fun `payload written before pending deletes existed loads without them`() {
        val decoded = WatchProgressCodec.decodePayload(
            """
            {"entries":[{"contentType":"movie","parentMetaId":"tt1","parentMetaType":"movie",
            "videoId":"tt1","title":"Movie","lastPositionMs":100,"durationMs":1000,
            "lastUpdatedEpochMs":10}],"lastSuccessfulPushEpochMs":5,"deltaCursorEventId":7,
            "deltaInitialized":true,"dirtyProgressKeys":["tt1"]}
            """.trimIndent(),
        )

        assertEquals(listOf("tt1"), decoded.entries.map(WatchProgressEntry::parentMetaId))
        assertEquals(setOf("tt1"), decoded.dirtyProgressKeys)
        assertEquals(7L, decoded.deltaCursorEventId)
        assertTrue(decoded.deltaInitialized)
        assertTrue(decoded.pendingDeleteKeys.isEmpty())
    }

    @Test
    fun `remote row written after the delete survives and drops the pending delete`() {
        val olderRemote = record(progressKey = "older", lastWatched = 100L)
        val newerRemote = record(progressKey = "newer", lastWatched = 300L)
        val untouchedRemote = record(progressKey = "untouched", lastWatched = 100L)

        val filter = filterServerProgressPendingDeletion(
            serverEntries = listOf(olderRemote, newerRemote, untouchedRemote),
            pendingDeletes = mapOf("older" to 200L, "newer" to 200L),
        )

        assertEquals(listOf(newerRemote, untouchedRemote), filter.serverEntries)
        assertEquals(setOf("newer"), filter.supersededKeys)
    }

    @Test
    fun `delta upsert of a row pending deletion is ignored unless it is newer than the delete`() {
        val staleUpsert = WatchProgressRepository.decideWatchProgressDeltaEvent(
            current = null,
            event = upsertEvent(progressKey = "movie", lastWatched = 100L),
            isLocalDirty = false,
            pendingDeleteAtEpochMs = 200L,
        )
        val newerUpsert = WatchProgressRepository.decideWatchProgressDeltaEvent(
            current = null,
            event = upsertEvent(progressKey = "movie", lastWatched = 300L),
            isLocalDirty = false,
            pendingDeleteAtEpochMs = 200L,
        )

        assertEquals(WatchProgressDeltaDecisionType.IGNORE, staleUpsert.type)
        assertEquals(WatchProgressDeltaDecisionType.UPSERT, newerUpsert.type)
    }

    @Test
    fun `flush never pushes a dirty key whose entry was deleted locally`() {
        val kept = entry(progressKey = "kept")

        val toPush = dirtyProgressEntriesToPush(
            localEntries = listOf(kept, entry(progressKey = "clean")),
            dirtyKeys = setOf("kept", "deleted-locally"),
        )

        assertEquals(listOf(kept), toPush)
    }

    @Test
    fun `flush makes one attempt per pass and still retries deletes when the push fails`() = runBlocking {
        var pushAttempts = 0
        var deleteAttempts = 0
        val failures = mutableListOf<Throwable>()

        flushPendingProgressSync(
            dirtyEntries = { listOf(entry(progressKey = "dirty")) },
            pendingDeletes = { mapOf("deleted" to 1L) },
            push = {
                pushAttempts += 1
                throw IllegalStateException("offline")
            },
            delete = { deleteAttempts += 1 },
            onFailure = { error -> failures += error },
        )

        assertEquals(1, pushAttempts)
        assertEquals(1, deleteAttempts)
        assertEquals(1, failures.size)
    }

    @Test
    fun `confirmed delete keeps a key that was deleted again in the meantime`() {
        val remaining = acknowledgePendingProgressDeletes(
            pendingDeletes = mapOf("confirmed" to 100L, "deleted-again" to 300L, "other" to 100L),
            deleted = mapOf("confirmed" to 100L, "deleted-again" to 100L),
        )

        assertEquals(mapOf("deleted-again" to 300L, "other" to 100L), remaining)
    }

    @Test
    fun `pending delete time is never older than the deleted version`() {
        val deletes = pendingProgressDeletesFor(
            entries = listOf(
                entry(progressKey = "older", lastUpdatedEpochMs = 100L),
                entry(progressKey = "from-a-faster-clock", lastUpdatedEpochMs = 900L),
            ),
            nowEpochMs = 500L,
        )

        assertEquals(mapOf("older" to 500L, "from-a-faster-clock" to 900L), deletes)
    }

    @Test
    fun `pending deletes are bounded by age and count`() {
        val now = WatchProgressPendingDeleteMaxAgeMs + 10_000L
        val expired = boundPendingProgressDeletes(
            pendingDeletes = mapOf("expired" to 9_999L, "fresh" to 10_000L),
            nowEpochMs = now,
        )
        val overflowing = (0 until WatchProgressPendingDeleteMaxCount + 2).associate { index ->
            "key-$index" to now - index
        }

        val bounded = boundPendingProgressDeletes(pendingDeletes = overflowing, nowEpochMs = now)

        assertEquals(setOf("fresh"), expired.keys)
        assertEquals(WatchProgressPendingDeleteMaxCount, bounded.size)
        assertTrue("key-0" in bounded)
        assertFalse("key-${WatchProgressPendingDeleteMaxCount + 1}" in bounded)
    }

    /** In-memory stand-in for the Nuvio sync server; `online = false` fails every call. */
    private class FakeProgressSyncAdapter : ProgressSyncAdapter {
        val rows = linkedMapOf<String, ProgressSyncRecord>()
        var online = true
        var pushCalls = 0
        var deleteCalls = 0

        override suspend fun pull(
            profileId: Int,
            sinceLastWatched: Long?,
            limit: Int?,
        ): List<ProgressSyncRecord> {
            check(online) { "offline" }
            return rows.values.toList()
        }

        override suspend fun push(
            profileId: Int,
            entries: Collection<WatchProgressEntry>,
        ) {
            pushCalls += 1
            check(online) { "offline" }
            entries.forEach { entry ->
                rows[entry.resolvedProgressKey()] = ProgressSyncRecord(
                    contentId = entry.parentMetaId,
                    contentType = entry.contentType,
                    videoId = entry.videoId,
                    season = entry.seasonNumber,
                    episode = entry.episodeNumber,
                    position = entry.lastPositionMs,
                    duration = entry.durationMs,
                    lastWatched = entry.lastUpdatedEpochMs,
                    progressKey = entry.resolvedProgressKey(),
                )
            }
        }

        override suspend fun delete(
            profileId: Int,
            entries: Collection<WatchProgressEntry>,
        ) {
            deleteCalls += 1
            check(online) { "offline" }
            entries.forEach { entry -> rows.remove(entry.resolvedProgressKey()) }
        }
    }

    /**
     * Mirrors the repository's bookkeeping (entries, dirty keys, pending deletes) on top of the
     * same pure functions, without its storage, auth and profile singletons.
     */
    private class FakeDevice(private val adapter: FakeProgressSyncAdapter) {
        var entries = mapOf<String, WatchProgressEntry>()
        var dirtyKeys = setOf<String>()
        var pendingDeletes = mapOf<String, Long>()
        val flushFailures = mutableListOf<Throwable>()

        suspend fun write(entry: WatchProgressEntry) {
            val key = entry.resolvedProgressKey()
            entries = entries + (key to entry)
            dirtyKeys = dirtyKeys + key
            pendingDeletes = pendingDeletes - key
            try {
                adapter.push(profileId = 1, entries = listOf(entry))
                dirtyKeys = dirtyKeys - key
            } catch (_: IllegalStateException) {
                // Offline: the row stays dirty.
            }
        }

        suspend fun delete(progressKey: String, nowEpochMs: Long) {
            val removed = entries.getValue(progressKey)
            entries = entries - progressKey
            dirtyKeys = dirtyKeys - progressKey
            val deletes = pendingProgressDeletesFor(entries = listOf(removed), nowEpochMs = nowEpochMs)
            pendingDeletes = boundPendingProgressDeletes(
                pendingDeletes = pendingDeletes + deletes,
                nowEpochMs = nowEpochMs,
            )
            try {
                adapter.delete(profileId = 1, entries = listOf(removed))
                pendingDeletes = acknowledgePendingProgressDeletes(pendingDeletes, deletes)
            } catch (_: IllegalStateException) {
                // Offline: the delete stays pending.
            }
        }

        suspend fun pull() {
            val filter = filterServerProgressPendingDeletion(
                serverEntries = adapter.pull(profileId = 1, sinceLastWatched = null, limit = null),
                pendingDeletes = pendingDeletes,
            )
            pendingDeletes = pendingDeletes.filterKeys { key -> key !in filter.supersededKeys }
            entries = WatchProgressRepository.mergeWatchProgressEntriesPreservingUnsynced(
                serverEntries = filter.serverEntries,
                localEntries = entries.values,
                dirtyProgressKeys = dirtyKeys,
            )
        }

        suspend fun flush() {
            flushPendingProgressSync(
                dirtyEntries = {
                    dirtyProgressEntriesToPush(localEntries = entries.values, dirtyKeys = dirtyKeys)
                },
                pendingDeletes = { pendingDeletes },
                push = { pushed ->
                    adapter.push(profileId = 1, entries = pushed)
                    dirtyKeys = dirtyKeys - pushed.map { entry -> entry.resolvedProgressKey() }.toSet()
                },
                delete = { deletes ->
                    adapter.delete(profileId = 1, entries = deletes.keys.map(::pendingDeleteEntry))
                    pendingDeletes = acknowledgePendingProgressDeletes(pendingDeletes, deletes)
                },
                onFailure = { error -> flushFailures += error },
            )
        }
    }

    private fun record(
        progressKey: String,
        lastWatched: Long,
    ): ProgressSyncRecord =
        ProgressSyncRecord(
            contentId = progressKey,
            contentType = "movie",
            videoId = progressKey,
            position = 100L,
            duration = 1_000L,
            lastWatched = lastWatched,
            progressKey = progressKey,
        )

    private fun upsertEvent(
        progressKey: String,
        lastWatched: Long,
    ): ProgressDeltaEvent =
        ProgressDeltaEvent(
            eventId = 1L,
            operation = "upsert",
            progressKey = progressKey,
            contentId = progressKey,
            contentType = "movie",
            videoId = progressKey,
            position = 100L,
            duration = 1_000L,
            lastWatched = lastWatched,
        )

    private fun entry(
        progressKey: String,
        lastUpdatedEpochMs: Long = 10L,
        lastPositionMs: Long = 100L,
    ): WatchProgressEntry =
        WatchProgressEntry(
            contentType = "movie",
            parentMetaId = progressKey,
            parentMetaType = "movie",
            videoId = progressKey,
            title = "Movie",
            lastPositionMs = lastPositionMs,
            durationMs = 1_000L,
            lastUpdatedEpochMs = lastUpdatedEpochMs,
            progressKey = progressKey,
        )
}
