package com.nuvio.app.features.watched

import com.nuvio.app.features.tracking.TrackingProviderId
import com.nuvio.app.features.watching.sync.WatchedSyncAdapter
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WatchedPendingSyncTest {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
    }

    // ── unsent Nuvio Sync marks ─────────────────────────────────────────

    @Test
    fun dirtyItemsToPush_onlyExistingItems_newestFirst_andCapped() {
        val old = watchedItem(id = "old", markedAtEpochMs = 1_000L)
        val mid = watchedItem(id = "mid", markedAtEpochMs = 2_000L)
        val new = watchedItem(id = "new", markedAtEpochMs = 3_000L)
        val items = listOf(old, mid, new).associateBy(::keyOf)

        val pushed = dirtyWatchedItemsToPush(
            localItems = items,
            dirtyKeys = setOf(keyOf(old), keyOf(new), "movie:gone"),
            maxCount = 1,
        )

        assertEquals(listOf(new), pushed)
        assertEquals(
            listOf(new, old),
            dirtyWatchedItemsToPush(localItems = items, dirtyKeys = setOf(keyOf(old), keyOf(new), "movie:gone")),
        )
        assertTrue(dirtyWatchedItemsToPush(localItems = items, dirtyKeys = emptySet()).isEmpty())
    }

    @Test
    fun failedMark_isPushedByTheFlushAfterTheNextPull() = runBlocking {
        val server = FakeWatchedSyncAdapter()
        val device = FakeDevice(server)
        val movie = watchedItem(id = "movie", markedAtEpochMs = 1_000L)

        server.online = false
        device.mark(movie)
        assertTrue(keyOf(movie) in device.dirtyKeys)
        assertTrue(server.rows.isEmpty())

        server.online = true
        device.pull()
        // The pull keeps the unsent mark locally and still dirty; only the flush sends it.
        assertTrue(keyOf(movie) in device.items)
        assertTrue(keyOf(movie) in device.dirtyKeys)
        assertTrue(server.rows.isEmpty())

        device.flush()
        assertTrue(keyOf(movie) in server.rows)
        assertTrue(device.dirtyKeys.isEmpty())

        // Idempotent: a second flush has nothing left to send.
        val pushesBefore = server.pushCount
        device.flush()
        assertEquals(pushesBefore, server.pushCount)
    }

    @Test
    fun flushThatFailsKeepsTheMarkDirtyForTheNextCycle() = runBlocking {
        val server = FakeWatchedSyncAdapter()
        val device = FakeDevice(server)
        val movie = watchedItem(id = "movie", markedAtEpochMs = 1_000L)
        server.online = false
        device.mark(movie)

        device.flush()

        assertTrue(keyOf(movie) in device.dirtyKeys)
        server.online = true
        device.flush()
        assertTrue(device.dirtyKeys.isEmpty())
        assertTrue(keyOf(movie) in server.rows)
    }

    @Test
    fun flush_pushFailureDoesNotBlockDeletes_andDeletesAreReadAfterThePush() = runBlocking {
        val calls = mutableListOf<String>()
        val failures = mutableListOf<Throwable>()
        var deletesRead = false
        flushPendingWatchedSync(
            dirtyItems = { listOf(watchedItem(id = "a", markedAtEpochMs = 1L)) },
            pendingDeletes = {
                deletesRead = true
                mapOf("movie:b" to watchedItem(id = "b", markedAtEpochMs = 2L))
            },
            push = {
                assertFalse(deletesRead)
                calls += "push"
                error("offline")
            },
            delete = { calls += "delete" },
            onFailure = failures::add,
        )

        assertEquals(listOf("push", "delete"), calls)
        assertEquals(1, failures.size)
    }

    @Test
    fun flush_withNothingPending_sendsNothing() = runBlocking {
        var calls = 0
        flushPendingWatchedSync(
            dirtyItems = { emptyList() },
            pendingDeletes = { emptyMap() },
            push = { calls += 1 },
            delete = { calls += 1 },
            onFailure = { calls += 1 },
        )
        assertEquals(0, calls)
    }

    @Test
    fun repushAfterDelete_coversItemsMarkedAgainUnderAnyTypeAlias() {
        // Tombstone: markedAtEpochMs is the deletion time.
        val deleted = watchedItem(id = "tt1", type = "series", season = 1, episode = 2, markedAtEpochMs = 10L)
        val markedAgain = watchedItem(id = "tt1", type = "tv", season = 1, episode = 2, markedAtEpochMs = 15L)
        val otherEpisode = watchedItem(id = "tt1", type = "series", season = 1, episode = 3, markedAtEpochMs = 15L)
        val items = listOf(markedAgain, otherEpisode).associateBy(::keyOf)

        assertEquals(
            setOf(keyOf(markedAgain)),
            watchedKeysToRepushAfterDelete(currentItems = items, deleted = listOf(deleted)),
        )
        assertTrue(watchedKeysToRepushAfterDelete(currentItems = emptyMap(), deleted = listOf(deleted)).isEmpty())
    }

    @Test
    fun repushAfterDelete_ignoresAliasEntriesOlderThanTheDelete() {
        val deleted = watchedItem(id = "tt1", type = "series", season = 1, episode = 2, markedAtEpochMs = 10L)
        val olderAlias = watchedItem(id = "tt1", type = "anime", season = 1, episode = 2, markedAtEpochMs = 5L)

        assertTrue(
            watchedKeysToRepushAfterDelete(
                currentItems = mapOf(keyOf(olderAlias) to olderAlias),
                deleted = listOf(deleted),
            ).isEmpty(),
        )
    }

    // ── tracker tombstones ──────────────────────────────────────────────

    @Test
    fun providerTombstone_keepsTheFieldsATrackerMatchesOn_andDropsThePoster() {
        val episode = WatchedItem(
            id = "tt1",
            type = "series",
            name = "Show",
            poster = "https://example.invalid/poster.jpg",
            releaseInfo = "2020",
            season = 1,
            episode = 2,
            videoId = "tt1:1:2",
            trackingProviderId = "simkl",
            trackingProviderItemId = "42",
            markedAtEpochMs = 9_000L,
        )

        val tombstone = pendingProviderWatchedDeletesFor(items = listOf(episode), nowEpochMs = 5_000L)
            .getValue(keyOf(episode))

        assertEquals(episode.copy(poster = null, markedAtEpochMs = 9_000L), tombstone)
        assertEquals(
            12_000L,
            pendingProviderWatchedDeletesFor(items = listOf(episode), nowEpochMs = 12_000L)
                .getValue(keyOf(episode)).markedAtEpochMs,
        )
    }

    @Test
    fun failedTrackerDelete_isNotResurrectedByPull_untilTheTrackerConfirmsIt() = runBlocking {
        val tracker = FakeWatchedSyncAdapter()
        val device = FakeTrackerDevice(tracker)
        val movie = watchedItem(id = "movie", markedAtEpochMs = 1_000L)
        tracker.rows[keyOf(movie)] = movie
        device.pull()
        assertTrue(keyOf(movie) in device.items)

        tracker.online = false
        device.unmark(key = keyOf(movie), nowEpochMs = 2_000L)
        assertTrue(keyOf(movie) in device.pendingDeletes.getValue(TrackingProviderId.TRAKT))

        tracker.online = true
        device.pullWithoutFlush()
        assertFalse(keyOf(movie) in device.items)
        assertTrue(keyOf(movie) in tracker.rows)

        device.flush()
        assertFalse(keyOf(movie) in tracker.rows)
        assertTrue(device.pendingDeletes.isEmpty())
        device.pull()
        assertFalse(keyOf(movie) in device.items)
    }

    @Test
    fun trackerMarkNewerThanTheDelete_supersedesTheTombstone() = runBlocking {
        val tracker = FakeWatchedSyncAdapter()
        val device = FakeTrackerDevice(tracker)
        val movie = watchedItem(id = "movie", markedAtEpochMs = 1_000L)
        tracker.rows[keyOf(movie)] = movie
        device.pull()
        tracker.online = false
        device.unmark(key = keyOf(movie), nowEpochMs = 2_000L)

        // Watched again on another device after the local delete.
        tracker.rows[keyOf(movie)] = movie.copy(markedAtEpochMs = 3_000L)
        tracker.online = true
        device.pullWithoutFlush()

        assertTrue(keyOf(movie) in device.items)
        assertTrue(device.pendingDeletes.isEmpty())
    }

    @Test
    fun localMarkCancelsOnlyThatTrackersTombstone() {
        val movie = watchedItem(id = "movie", markedAtEpochMs = 1_000L)
        val other = watchedItem(id = "other", markedAtEpochMs = 1_000L)
        val pending = mapOf(
            TrackingProviderId.TRAKT to pendingProviderWatchedDeletesFor(listOf(movie), nowEpochMs = 2_000L),
            TrackingProviderId.SIMKL to pendingProviderWatchedDeletesFor(listOf(movie, other), nowEpochMs = 2_000L),
        )

        val traktCancelled = cancelPendingProviderWatchedDeletes(
            pendingDeletes = pending,
            providerId = TrackingProviderId.TRAKT,
            markedItems = listOf(movie.copy(type = "film")),
        )
        assertNull(traktCancelled[TrackingProviderId.TRAKT])
        assertEquals(pending[TrackingProviderId.SIMKL], traktCancelled[TrackingProviderId.SIMKL])

        val simklCancelled = cancelPendingProviderWatchedDeletes(
            pendingDeletes = pending,
            providerId = TrackingProviderId.SIMKL,
            markedItems = listOf(movie),
        )
        assertEquals(setOf(keyOf(other)), simklCancelled.getValue(TrackingProviderId.SIMKL).keys)
        assertEquals(
            pending,
            cancelPendingProviderWatchedDeletes(pending, TrackingProviderId.MDBLIST, listOf(movie)),
        )
    }

    @Test
    fun restoredTrackerTombstones_areBounded_andLoseAgainstStoredItems() {
        val now = 100L * 24L * 60L * 60L * 1_000L
        val kept = watchedItem(id = "kept", markedAtEpochMs = now - 1_000L)
        val expired = watchedItem(id = "expired", markedAtEpochMs = now - WatchedPendingDeleteMaxAgeMs - 1L)
        val stored = watchedItem(id = "stored", markedAtEpochMs = now - 1_000L)
        val onlyExpired = watchedItem(id = "solo", markedAtEpochMs = 0L)

        val restored = restorePendingProviderWatchedDeletes(
            stored = mapOf(
                TrackingProviderId.TRAKT to listOf(kept, expired, stored),
                TrackingProviderId.SIMKL to listOf(onlyExpired),
            ),
            storedItemKeys = mapOf(TrackingProviderId.TRAKT to setOf(keyOf(stored))),
            nowEpochMs = now,
        )

        assertEquals(setOf(TrackingProviderId.TRAKT), restored.keys)
        assertEquals(setOf(keyOf(kept)), restored.getValue(TrackingProviderId.TRAKT).keys)
    }

    @Test
    fun trackerFlush_sendsTheNewestTombstonesUpToTheCap() {
        val tombstones = (1..5).associate { index ->
            val item = watchedItem(id = "m$index", markedAtEpochMs = index * 1_000L)
            keyOf(item) to item
        }

        val batch = providerWatchedDeletesToFlush(pendingDeletes = tombstones, maxCount = 2)

        assertEquals(setOf("m5", "m4"), batch.values.mapTo(mutableSetOf()) { it.id })
        assertEquals(tombstones, providerWatchedDeletesToFlush(pendingDeletes = tombstones, maxCount = 5))
    }

    @Test
    fun withProviderPendingDeletes_dropsATrackerWithoutTombstones() {
        val movie = watchedItem(id = "movie", markedAtEpochMs = 1L)
        val tombstones = mapOf(keyOf(movie) to movie)
        val added = withProviderPendingDeletes(emptyMap(), TrackingProviderId.MDBLIST, tombstones)
        assertEquals(mapOf(TrackingProviderId.MDBLIST to tombstones), added)
        assertTrue(withProviderPendingDeletes(added, TrackingProviderId.MDBLIST, emptyMap()).isEmpty())
    }

    @Test
    fun extraKeysOfATombstonedItem_areHidden() {
        val episode = watchedItem(id = "tt1", type = "series", season = 1, episode = 2, markedAtEpochMs = 1L)
        val aliasKeys = watchedItemKeys(type = "series", id = "tt1", season = 1, episode = 2)
        val unrelated = watchedItemKey(type = "series", id = "tt9", season = 1, episode = 2)

        val filtered = extraWatchedKeysWithoutPendingDeletes(
            extraKeys = aliasKeys + unrelated,
            pendingDeletes = mapOf(keyOf(episode) to episode),
        )

        assertEquals(setOf(unrelated), filtered)
        assertEquals(aliasKeys, extraWatchedKeysWithoutPendingDeletes(aliasKeys, emptyMap()))
    }

    // ── persisted payload compatibility ─────────────────────────────────

    @Test
    fun providerPayloadWithoutPendingDeletes_stillDecodes() {
        val legacy = """{"providerPayloads":{"trakt":{"dirtyWatchedKeys":["movie:a"]}}}"""

        val decoded = json.decodeFromString<StoredWatchedPayload>(legacy)

        val provider = decoded.providerPayloads.getValue("trakt")
        assertEquals(setOf("movie:a"), provider.dirtyWatchedKeys)
        assertTrue(provider.pendingDeletes.isEmpty())
    }

    @Test
    fun providerPendingDeletes_roundTrip() {
        val tombstone = watchedItem(id = "movie", markedAtEpochMs = 2_000L)
        val payload = StoredWatchedPayload(
            providerPayloads = mapOf(
                "trakt" to StoredProviderWatchedPayload(pendingDeletes = listOf(tombstone)),
            ),
        )

        val decoded = json.decodeFromString<StoredWatchedPayload>(json.encodeToString(payload))

        assertEquals(listOf(tombstone), decoded.providerPayloads.getValue("trakt").pendingDeletes)
    }

    // ── fakes ───────────────────────────────────────────────────────────

    private class FakeWatchedSyncAdapter : WatchedSyncAdapter {
        val rows = mutableMapOf<String, WatchedItem>()
        var online = true
        var pushCount = 0

        override suspend fun pull(profileId: Int, pageSize: Int): List<WatchedItem> {
            check(online) { "offline" }
            return rows.values.toList()
        }

        override suspend fun push(profileId: Int, items: Collection<WatchedItem>) {
            check(online) { "offline" }
            pushCount += 1
            items.forEach { item -> rows[watchedItemKey(item.type, item.id, item.season, item.episode)] = item }
        }

        override suspend fun delete(profileId: Int, items: Collection<WatchedItem>) {
            check(online) { "offline" }
            items.forEach { item -> rows.remove(watchedItemKey(item.type, item.id, item.season, item.episode)) }
        }
    }

    /** Mirrors the repository's Nuvio mark bookkeeping (items, dirty keys) on the pure functions. */
    private class FakeDevice(private val adapter: FakeWatchedSyncAdapter) {
        var items = mapOf<String, WatchedItem>()
        var dirtyKeys = setOf<String>()

        suspend fun mark(item: WatchedItem) {
            val key = watchedItemKey(item.type, item.id, item.season, item.episode)
            items = items + (key to item)
            dirtyKeys = dirtyKeys + key
            try {
                adapter.push(profileId = 1, items = listOf(item))
                dirtyKeys = acknowledgeSuccessfulWatchedPush(items, dirtyKeys, listOf(item))
            } catch (_: IllegalStateException) {
                // Offline: the mark stays dirty.
            }
        }

        suspend fun pull() {
            val merged = mergeWatchedSnapshot(
                serverItems = adapter.pull(profileId = 1, pageSize = 900),
                localItems = items.values,
                dirtyKeys = dirtyKeys,
            )
            items = merged.items
            dirtyKeys = merged.dirtyKeys
        }

        suspend fun flush() {
            flushPendingWatchedSync(
                dirtyItems = { dirtyWatchedItemsToPush(localItems = items, dirtyKeys = dirtyKeys) },
                pendingDeletes = { emptyMap() },
                push = { pushed ->
                    adapter.push(profileId = 1, items = pushed)
                    dirtyKeys = acknowledgeSuccessfulWatchedPush(items, dirtyKeys, pushed)
                },
                delete = {},
                onFailure = {},
            )
        }
    }

    /** Mirrors the repository's tracker-source bookkeeping (items, tombstones per tracker). */
    private class FakeTrackerDevice(private val tracker: FakeWatchedSyncAdapter) {
        private val providerId = TrackingProviderId.TRAKT
        var items = mapOf<String, WatchedItem>()
        var pendingDeletes = mapOf<TrackingProviderId, Map<String, WatchedItem>>()

        suspend fun unmark(key: String, nowEpochMs: Long) {
            val removed = items.getValue(key)
            items = items - key
            val deletes = pendingProviderWatchedDeletesFor(items = listOf(removed), nowEpochMs = nowEpochMs)
            pendingDeletes = withProviderPendingDeletes(
                pendingDeletes = pendingDeletes,
                providerId = providerId,
                tombstones = boundPendingWatchedDeletes(
                    pendingDeletes = pendingDeletes[providerId].orEmpty() + deletes,
                    nowEpochMs = nowEpochMs,
                ),
            )
            try {
                tracker.delete(profileId = 1, items = listOf(removed))
                acknowledge(deletes)
            } catch (_: IllegalStateException) {
                // Offline: the tombstone stays.
            }
        }

        suspend fun pullWithoutFlush() {
            val filter = filterServerWatchedPendingDeletion(
                serverItems = tracker.pull(profileId = 1, pageSize = 900),
                pendingDeletes = pendingDeletes[providerId].orEmpty(),
            )
            pendingDeletes = withProviderPendingDeletes(
                pendingDeletes = pendingDeletes,
                providerId = providerId,
                tombstones = pendingDeletes[providerId].orEmpty()
                    .filterKeys { key -> key !in filter.supersededKeys },
            )
            items = mergeWatchedSnapshot(
                serverItems = filter.serverItems,
                localItems = items.values,
                dirtyKeys = emptySet(),
                acknowledgeDirtyByPresence = true,
            ).items
        }

        suspend fun pull() {
            pullWithoutFlush()
            flush()
        }

        suspend fun flush() {
            val deletes = pendingDeletes[providerId].orEmpty()
            if (deletes.isEmpty()) return
            try {
                tracker.delete(profileId = 1, items = deletes.values)
                acknowledge(deletes)
            } catch (_: IllegalStateException) {
                // Offline: retried after the next pull.
            }
        }

        private fun acknowledge(deletes: Map<String, WatchedItem>) {
            pendingDeletes = withProviderPendingDeletes(
                pendingDeletes = pendingDeletes,
                providerId = providerId,
                tombstones = acknowledgePendingWatchedDeletes(pendingDeletes[providerId].orEmpty(), deletes),
            )
        }
    }

    private fun keyOf(item: WatchedItem): String =
        watchedItemKey(item.type, item.id, item.season, item.episode)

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
