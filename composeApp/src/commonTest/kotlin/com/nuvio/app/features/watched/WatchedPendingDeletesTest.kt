package com.nuvio.app.features.watched

import com.nuvio.app.features.watching.sync.WatchedSyncAdapter
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WatchedPendingDeletesTest {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
    }

    @Test
    fun failedDelete_isNotResurrectedByPull_andIsDeletedByFlush() = runBlocking {
        val server = FakeWatchedSyncAdapter()
        val device = FakeDevice(server)
        val movie = watchedItem(id = "movie", markedAtEpochMs = 1_000L)
        val key = watchedItemKey(movie.type, movie.id)
        device.mark(movie)
        assertTrue(key in server.rows)

        server.online = false
        device.unmark(key = key, nowEpochMs = 2_000L)

        assertEquals(setOf(key), device.pendingDeletes.keys)
        assertTrue(key in server.rows)

        server.online = true
        device.pull()

        assertFalse(key in device.items)
        assertEquals(setOf(key), device.pendingDeletes.keys)

        device.flush()

        assertFalse(key in server.rows)
        assertTrue(device.pendingDeletes.isEmpty())

        device.pull()

        assertFalse(key in device.items)
    }

    @Test
    fun markAfterFailedDelete_cancelsPendingDelete() = runBlocking {
        val server = FakeWatchedSyncAdapter()
        val device = FakeDevice(server)
        val movie = watchedItem(id = "movie", markedAtEpochMs = 1_000L)
        val key = watchedItemKey(movie.type, movie.id)
        device.mark(movie)

        server.online = false
        device.unmark(key = key, nowEpochMs = 2_000L)
        device.mark(movie.copy(markedAtEpochMs = 3_000L))

        assertTrue(device.pendingDeletes.isEmpty())

        server.online = true
        device.pull()
        device.flush()

        assertEquals(3_000L, device.items.getValue(key).markedAtEpochMs)
        assertTrue(key in server.rows)
        assertEquals(1, server.deleteCalls)
    }

    @Test
    fun newMark_cancelsPendingDeleteOfAnyTypeAlias() {
        val pendingDeletes = pendingWatchedDeletesFor(
            items = listOf(
                watchedItem(id = "show", type = "series", season = 1, episode = 2, markedAtEpochMs = 100L),
                watchedItem(id = "show", type = "series", season = 1, episode = 3, markedAtEpochMs = 100L),
            ),
            nowEpochMs = 200L,
        )

        val remaining = cancelPendingWatchedDeletes(
            pendingDeletes = pendingDeletes,
            markedItems = listOf(
                watchedItem(id = "show", type = "tv", season = 1, episode = 2, markedAtEpochMs = 300L),
            ),
        )

        assertEquals(setOf(watchedItemKey("series", "show", 1, 3)), remaining.keys)
    }

    @Test
    fun payloadWrittenBeforePendingDeletes_loadsWithoutThem() {
        val restored = json.decodeFromString<StoredWatchedPayload>(
            "{\"items\":[{\"id\":\"tt1\",\"type\":\"movie\",\"name\":\"Movie\",\"markedAtEpochMs\":10}]," +
                "\"dirtyWatchedKeys\":[\"movie:tt1:-1:-1\"]}",
        )

        assertEquals(listOf("tt1"), restored.items.map(WatchedItem::id))
        assertEquals(setOf("movie:tt1:-1:-1"), restored.dirtyWatchedKeys)
        assertTrue(restored.pendingDeletes.isEmpty())
    }

    @Test
    fun pendingDeletes_roundTripThroughStoredPayload() {
        val pendingDeletes = pendingWatchedDeletesFor(
            items = listOf(
                watchedItem(id = "show", type = "series", season = 1, episode = 2, markedAtEpochMs = 100L)
                    .copy(name = "Show", poster = "poster"),
            ),
            nowEpochMs = 200L,
        )

        val restored = json.decodeFromString<StoredWatchedPayload>(
            json.encodeToString(StoredWatchedPayload(pendingDeletes = pendingDeletes.values.toList())),
        )

        assertEquals(
            listOf(
                WatchedItem(
                    id = "show",
                    type = "series",
                    name = "",
                    season = 1,
                    episode = 2,
                    markedAtEpochMs = 200L,
                ),
            ),
            restored.pendingDeletes,
        )
    }

    @Test
    fun remoteItemMarkedAfterDelete_survivesAndDropsPendingDelete() {
        val olderRemote = watchedItem(id = "older", markedAtEpochMs = 100L)
        val newerRemote = watchedItem(id = "newer", markedAtEpochMs = 300L)
        val untouchedRemote = watchedItem(id = "untouched", markedAtEpochMs = 100L)
        val pendingDeletes = pendingWatchedDeletesFor(
            items = listOf(olderRemote, newerRemote.copy(markedAtEpochMs = 100L)),
            nowEpochMs = 200L,
        )

        val filter = filterServerWatchedPendingDeletion(
            serverItems = listOf(olderRemote, newerRemote, untouchedRemote),
            pendingDeletes = pendingDeletes,
        )

        assertEquals(listOf(newerRemote, untouchedRemote), filter.serverItems)
        assertEquals(setOf(watchedItemKey("movie", "newer")), filter.supersededKeys)
    }

    @Test
    fun pendingDeleteTime_isNeverOlderThanDeletedMark() {
        val deletes = pendingWatchedDeletesFor(
            items = listOf(
                watchedItem(id = "older", markedAtEpochMs = 100L),
                watchedItem(id = "from-a-faster-clock", markedAtEpochMs = 900L),
            ),
            nowEpochMs = 500L,
        )

        assertEquals(500L, deletes.getValue(watchedItemKey("movie", "older")).markedAtEpochMs)
        assertEquals(900L, deletes.getValue(watchedItemKey("movie", "from-a-faster-clock")).markedAtEpochMs)
    }

    @Test
    fun confirmedDelete_keepsItemDeletedAgainInTheMeantime() {
        val confirmed = watchedItem(id = "confirmed", markedAtEpochMs = 100L)
        val deletedAgain = watchedItem(id = "deleted-again", markedAtEpochMs = 100L)
        val firstDeletes = pendingWatchedDeletesFor(items = listOf(confirmed, deletedAgain), nowEpochMs = 200L)
        val pendingDeletes = firstDeletes +
            pendingWatchedDeletesFor(items = listOf(deletedAgain), nowEpochMs = 400L)

        val remaining = acknowledgePendingWatchedDeletes(
            pendingDeletes = pendingDeletes,
            deleted = firstDeletes,
        )

        assertEquals(setOf(watchedItemKey("movie", "deleted-again")), remaining.keys)
    }

    @Test
    fun pendingDeletes_areBoundedByAgeAndCount() {
        val now = WatchedPendingDeleteMaxAgeMs + 10_000L
        val expired = boundPendingWatchedDeletes(
            pendingDeletes = mapOf(
                "expired" to watchedItem(id = "expired", markedAtEpochMs = 9_999L),
                "fresh" to watchedItem(id = "fresh", markedAtEpochMs = 10_000L),
            ),
            nowEpochMs = now,
        )
        val overflowing = (0 until WatchedPendingDeleteMaxCount + 2).associate { index ->
            "key-$index" to watchedItem(id = "key-$index", markedAtEpochMs = now - index)
        }

        val bounded = boundPendingWatchedDeletes(pendingDeletes = overflowing, nowEpochMs = now)

        assertEquals(setOf("fresh"), expired.keys)
        assertEquals(WatchedPendingDeleteMaxCount, bounded.size)
        assertTrue("key-0" in bounded)
        assertFalse("key-${WatchedPendingDeleteMaxCount + 1}" in bounded)
    }

    /** In-memory stand-in for Nuvio Sync; `online = false` fails every call. */
    private class FakeWatchedSyncAdapter : WatchedSyncAdapter {
        val rows = linkedMapOf<String, WatchedItem>()
        var online = true
        var deleteCalls = 0

        override suspend fun pull(
            profileId: Int,
            pageSize: Int,
        ): List<WatchedItem> {
            check(online) { "offline" }
            return rows.values.toList()
        }

        override suspend fun push(
            profileId: Int,
            items: Collection<WatchedItem>,
        ) {
            check(online) { "offline" }
            items.forEach { item ->
                rows[watchedItemKey(item.type, item.id, item.season, item.episode)] = item
            }
        }

        override suspend fun delete(
            profileId: Int,
            items: Collection<WatchedItem>,
        ) {
            deleteCalls += 1
            check(online) { "offline" }
            // Like the server: by content id, season and episode, whatever the type.
            items.forEach { item ->
                rows.values.removeAll { row ->
                    row.id == item.id && row.season == item.season && row.episode == item.episode
                }
            }
        }
    }

    /**
     * Mirrors the repository's Nuvio bookkeeping (items, dirty keys, pending deletes) on top of the
     * same pure functions, without its storage, auth and profile singletons.
     */
    private class FakeDevice(private val adapter: FakeWatchedSyncAdapter) {
        var items = mapOf<String, WatchedItem>()
        var dirtyKeys = setOf<String>()
        var pendingDeletes = mapOf<String, WatchedItem>()

        suspend fun mark(item: WatchedItem) {
            val key = watchedItemKey(item.type, item.id, item.season, item.episode)
            items = items + (key to item)
            dirtyKeys = dirtyKeys + key
            pendingDeletes = cancelPendingWatchedDeletes(pendingDeletes, listOf(item))
            try {
                adapter.push(profileId = 1, items = listOf(item))
                dirtyKeys = acknowledgeSuccessfulWatchedPush(items, dirtyKeys, listOf(item))
            } catch (_: IllegalStateException) {
                // Offline: the mark stays dirty.
            }
        }

        suspend fun unmark(key: String, nowEpochMs: Long) {
            val removed = items.getValue(key)
            items = items - key
            dirtyKeys = dirtyKeys - key
            val deletes = pendingWatchedDeletesFor(items = listOf(removed), nowEpochMs = nowEpochMs)
            pendingDeletes = boundPendingWatchedDeletes(
                pendingDeletes = pendingDeletes + deletes,
                nowEpochMs = nowEpochMs,
            )
            try {
                adapter.delete(profileId = 1, items = listOf(removed))
                pendingDeletes = acknowledgePendingWatchedDeletes(pendingDeletes, deletes)
            } catch (_: IllegalStateException) {
                // Offline: the delete stays pending.
            }
        }

        suspend fun pull() {
            val filter = filterServerWatchedPendingDeletion(
                serverItems = adapter.pull(profileId = 1, pageSize = 900),
                pendingDeletes = pendingDeletes,
            )
            pendingDeletes = pendingDeletes.filterKeys { key -> key !in filter.supersededKeys }
            val merged = mergeWatchedSnapshot(
                serverItems = filter.serverItems,
                localItems = items.values,
                dirtyKeys = dirtyKeys,
            )
            items = merged.items
            dirtyKeys = merged.dirtyKeys
        }

        suspend fun flush() {
            val deletes = pendingDeletes
            if (deletes.isEmpty()) return
            try {
                adapter.delete(profileId = 1, items = deletes.values)
                pendingDeletes = acknowledgePendingWatchedDeletes(pendingDeletes, deletes)
            } catch (_: IllegalStateException) {
                // Offline: retried on the next flush.
            }
        }
    }

    private fun watchedItem(
        id: String,
        type: String = "movie",
        season: Int? = null,
        episode: Int? = null,
        markedAtEpochMs: Long,
    ): WatchedItem = WatchedItem(
        id = id,
        type = type,
        name = id,
        season = season,
        episode = episode,
        markedAtEpochMs = markedAtEpochMs,
    )
}
