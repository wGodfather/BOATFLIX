package com.nuvio.app.features.streams

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlin.test.*

class StreamLoadResumeTest {
    private fun torrent(addonId: String, hash: Char, fileIdx: Int? = null) = StreamItem(name = "Example 1080p", addonName = addonId,
        addonId = addonId, infoHash = hash.toString().repeat(40), fileIdx = fileIdx, seeders = 50)

    private fun direct(addonId: String, url: String) = StreamItem(name = "Example 1080p", addonName = addonId, addonId = addonId, url = url)

    private fun group(addonId: String, vararg streams: StreamItem, loading: Boolean = false, error: String? = null) =
        AddonStreamGroup(addonName = addonId, addonId = addonId, streams = streams.toList(), isLoading = loading, error = error)

    private val loading = StreamsUiState(
        requestToken = "request", loadId = 1L, isAnyLoading = true, selectedFilter = "fast",
        groups = listOf(
            group("fast", torrent("fast", 'a')),
            group("slow", torrent("slow", 'b'), direct("slow", "https://example.invalid/signed-1"), loading = true),
            group("silent", loading = true),
        ),
        filteredStreams = listOf("fast", "slow").map { FilteredStream(torrent(it, 'c'), StreamFilterReason.TooFewSeeders, needsVerification = true) },
    )

    @Test fun `choosing a source remembers the providers that had not answered`() {
        val stopped = loading.stopped(loadId = 2L)
        assertEquals(setOf("slow", "silent"), stopped.interruptedAddonIds)
        assertFalse(stopped.isAnyLoading)
        assertTrue(stopped.groups.none { it.isLoading })
        assertEquals(2L, stopped.loadId) // The stopped load cannot write into it any more.
        // The same request is not complete, another one is not concerned.
        assertTrue(stopped.wasInterrupted("request"))
        assertFalse(stopped.wasInterrupted("other"))
        // A finished list stays what it is.
        val finished = loading.copy(isAnyLoading = false, groups = loading.groups.map { it.copy(isLoading = false) })
        assertSame(finished, finished.stopped(loadId = 2L))
        assertFalse(finished.wasInterrupted("request"))
    }

    @Test fun `a resumed list keeps what it shows and loads only what was missing`() {
        val resumed = loading.stopped(2L).copy(autoPlayStream = torrent("fast", 'a'), isDirectAutoPlayFlow = true, showDirectAutoPlayOverlay = true)
            .resumed(setOf("slow", "silent"))
        assertEquals(listOf(false, true, true), resumed.groups.map { it.isLoading })
        assertTrue(resumed.isAnyLoading)
        assertTrue(resumed.interruptedAddonIds.isEmpty())
        assertEquals("fast", resumed.selectedFilter)
        // A torrent is recognised when it arrives again; a direct link may be a new one, so it is left to come back.
        assertEquals(listOf(torrent("slow", 'b')), resumed.groups[1].streams)
        assertEquals(listOf("fast"), resumed.filteredStreams.map { it.stream.addonId })
        // The viewer has chosen once already: nothing starts by itself.
        assertNull(resumed.autoPlayStream)
        assertFalse(resumed.isDirectAutoPlayFlow || resumed.showDirectAutoPlayOverlay)
        // A provider that has gone in the meantime does not load for ever.
        assertEquals(listOf(false, true, false), loading.stopped(2L).resumed(setOf("slow")).groups.map { it.isLoading })
        assertFalse(loading.stopped(2L).resumed(emptySet()).isAnyLoading)
    }

    @Test fun `a source is recognised by what it plays and not by its label`() {
        val first = torrent("a", 'd', fileIdx = 3)
        assertEquals(first.listingIdentity(), first.copy(name = "Renamed", infoHash = "D".repeat(40)).listingIdentity())
        assertNotEquals(first.listingIdentity(), first.copy(fileIdx = 4).listingIdentity())
        assertNotEquals(direct("a", "https://example.invalid/1").listingIdentity(), direct("a", "https://example.invalid/2").listingIdentity())
    }

    @Test fun `a burst of arrivals becomes one step per provider and loses nothing`() {
        val a1 = torrent("a", 'a'); val a2 = torrent("a", 'b'); val p1 = torrent("p", 'c'); val p2 = torrent("p", 'd')
        val steps = listOf(
            StreamLoadCompletion.Addon(group("a", a1, loading = true), isFinal = false),
            StreamLoadCompletion.PluginScraper("p", listOf(p1), error = null, isFinal = false),
            StreamLoadCompletion.Addon(group("a", a2, loading = true), isFinal = false),
            StreamLoadCompletion.PluginScraper("p", emptyList(), error = "first"),
            StreamLoadCompletion.PluginScraper("p", listOf(p2), error = null, isFinal = false),
            StreamLoadCompletion.PluginScraper("p", emptyList(), error = "second"),
            StreamLoadCompletion.Addon(group("a")),
        ).joinedPerProvider()
        assertEquals(2, steps.size)
        val addon = assertIs<StreamLoadCompletion.Addon>(steps[0])
        assertEquals(listOf(a1, a2), addon.group.streams)
        assertTrue(addon.isFinal)
        assertFalse(addon.group.isLoading)
        val plugin = assertIs<StreamLoadCompletion.PluginScraper>(steps[1])
        assertEquals(listOf(p1, p2), plugin.streams)
        assertEquals(2, plugin.finishedScrapers)
        assertEquals("first", plugin.error)
        // Without an end the provider keeps loading.
        val open = listOf(a1, a2).map { StreamLoadCompletion.Addon(group("a", it, loading = true), isFinal = false) }.joinedPerProvider().single()
        assertFalse(assertIs<StreamLoadCompletion.Addon>(open).isFinal)
        assertTrue(open.group.isLoading)
    }

    @Test fun `an addon that does not answer is an error and not a cancellation`() = runBlocking {
        val result = runCatchingUnlessCancelled { fetchAddonStreamsText("https://example.invalid", false, timeoutMs = 20L) { _, _ -> awaitCancellation() } }
        val error = assertNotNull(result.exceptionOrNull())
        assertFalse(error is CancellationException)
        assertEquals("answer", fetchAddonStreamsText("https://example.invalid", false) { _, _ -> "answer" })
    }

    @Test fun `a finished list is kept for a while and only the last few`() {
        fun finished(atMs: Long?) = StreamsUiState(requestToken = "r", groups = listOf(group("a", torrent("a", 'a'))), completedAtMs = atMs)
        val lists = FinishedStreamLists(capacity = 2, maxAgeMs = 100L)
        lists.remember("one", finished(1_000L), verify = null)
        assertEquals(1_000L, lists.find("one", nowMs = 1_100L)?.state?.completedAtMs)
        assertNull(lists.find("one", nowMs = 1_101L))
        for (key in listOf("one", "two", "three")) lists.remember(key, finished(1_000L), verify = null)
        assertNull(lists.find("one", nowMs = 1_000L))
        assertNotNull(lists.find("two", nowMs = 1_000L))
        assertNotNull(lists.find("three", nowMs = 1_000L))
        // Unfinished, interrupted, empty or incomplete lists are asked for again.
        for ((index, state) in listOf(
            finished(null), finished(1_000L).copy(isAnyLoading = true), finished(1_000L).copy(interruptedAddonIds = setOf("b")),
            finished(1_000L).copy(groups = listOf(group("a"))),
            finished(1_000L).let { it.copy(groups = it.groups + group("b", error = "timeout")) },
        ).withIndex()) {
            lists.remember("bad$index", state, verify = null)
            assertNull(lists.find("bad$index", nowMs = 1_000L), "state $index")
        }
        lists.clear()
        assertNull(lists.find("three", nowMs = 1_000L))
    }
}
