package com.nuvio.app.features.player

import com.nuvio.app.features.streams.StreamItem
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class PlayerSmallRulesV151Test {
    private val hash = "0123456789abcdef0123456789abcdef01234567"

    @Test
    fun theRunningTorrentIsMarkedInTheSourceList() {
        val stream = StreamItem(infoHash = hash, fileIdx = 2, addonName = "A", addonId = "a")
        val sentinel = "torrent://$hash?index=2"
        assertTrue(stream.isCurrentPlayerStream(sentinel, "A", "torrent:$hash:2"))
        assertFalse(stream.copy(fileIdx = 3).isCurrentPlayerStream(sentinel, "A", "torrent:$hash:2"))
        assertFalse(stream.isCurrentPlayerStream(sentinel, "A", null))
    }

    @Test
    fun directSourcesAreStillMarkedByTheirUrl() {
        val stream = StreamItem(url = "https://example.com/a.mkv", addonName = "A", addonId = "a")
        assertTrue(stream.isCurrentPlayerStream("https://example.com/a.mkv", "A", "hash:a:1::"))
        assertFalse(stream.isCurrentPlayerStream("https://example.com/b.mkv", "A", "url:https://example.com/b.mkv"))
    }

    @Test
    fun subtitleSearchRowSaysWhyThereIsNothing() {
        assertEquals(SubtitleFetchHint.NoAddon, resolveSubtitleFetchHint(hasSubtitleAddon = false, noneFound = true))
        assertEquals(SubtitleFetchHint.NoneFound, resolveSubtitleFetchHint(hasSubtitleAddon = true, noneFound = true))
        assertEquals(SubtitleFetchHint.Fetch, resolveSubtitleFetchHint(hasSubtitleAddon = true, noneFound = false))
        assertFalse(SubtitleFetchHint.NoAddon.canFetch)
    }

    @Test
    fun deviceLanguageComesFirstInTheSubtitleList() {
        val tracks = listOf(
            SubtitleTrack(index = 0, id = "1", label = "Arabic", language = "ar"),
            SubtitleTrack(index = 1, id = "2", label = "Turkish", language = "tr"),
        )
        fun keys(onlyPreferred: Boolean) = buildSubtitleLanguageItems(
            subtitleTracks = tracks,
            addonSubtitles = emptyList(),
            preferredLanguage = SubtitleLanguageOption.DEVICE,
            secondaryPreferredLanguage = null,
            showOnlyPreferredLanguages = onlyPreferred,
            selectedLanguageKey = SubtitleOffLanguageKey,
            deviceLanguages = listOf("tr"),
        ).map { it.key }

        assertEquals(listOf(SubtitleOffLanguageKey, "tr", "ar"), keys(onlyPreferred = false))
        assertEquals(listOf(SubtitleOffLanguageKey, "tr"), keys(onlyPreferred = true))
    }

    @Test
    fun nextEpisodeSearchStartsInTheLastMinutes() {
        // 45 min: 95 % (42:45) comes after "3 minutes left" (42:00).
        assertFalse(isNextEpisodeSearchDue(positionMs = 2_550_000L, durationMs = 2_700_000L))
        assertTrue(isNextEpisodeSearchDue(positionMs = 2_565_000L, durationMs = 2_700_000L))
        // 2 h: "3 minutes left" comes after 95 %.
        assertFalse(isNextEpisodeSearchDue(positionMs = 6_900_000L, durationMs = 7_200_000L))
        assertTrue(isNextEpisodeSearchDue(positionMs = 7_020_000L, durationMs = 7_200_000L))
        assertFalse(isNextEpisodeSearchDue(positionMs = 5_000L, durationMs = 0L))
    }

    @Test
    fun aTapOpensTheListAtOnceOnlyWhenNoReleaseGroupCanMatch() {
        assertTrue(opensNextEpisodeListAtOnce(automatic = false, bingeGroupOnly = true, preferredBingeGroup = null))
        assertFalse(opensNextEpisodeListAtOnce(automatic = false, bingeGroupOnly = true, preferredBingeGroup = "group"))
        assertFalse(opensNextEpisodeListAtOnce(automatic = false, bingeGroupOnly = false, preferredBingeGroup = null))
        assertFalse(opensNextEpisodeListAtOnce(automatic = true, bingeGroupOnly = true, preferredBingeGroup = null))
    }

    @Test
    fun onlyAnAutomaticStartWaitsOnceASourceIsChosen() = runTest {
        val chosen = CompletableDeferred(Unit)
        waitForNextEpisodeSource(automatic = false, timeoutMs = 10_000L, chosen = chosen)
        assertEquals(0L, currentTime)
        waitForNextEpisodeSource(automatic = true, timeoutMs = 10_000L, chosen = chosen)
        assertEquals(10_000L, currentTime)
        waitForNextEpisodeSource(automatic = false, timeoutMs = 10_000L, chosen = CompletableDeferred())
        assertEquals(20_000L, currentTime)
    }

    @Test
    fun endTimeFollowsPositionAndSpeed() {
        assertEquals(1_600_000L, playbackEndEpochMs(1_000_000L, positionMs = 0L, durationMs = 600_000L, speed = 1f))
        assertEquals(1_150_000L, playbackEndEpochMs(1_000_000L, positionMs = 300_000L, durationMs = 600_000L, speed = 2f))
        assertEquals(1_600_000L, playbackEndEpochMs(1_000_000L, positionMs = 0L, durationMs = 600_000L, speed = 0f))
        assertNull(playbackEndEpochMs(1_000_000L, positionMs = 0L, durationMs = 0L, speed = 1f))
        assertNull(playbackEndEpochMs(1_000_000L, positionMs = 600_000L, durationMs = 600_000L, speed = 1f))
    }

    @Test
    fun endTimeIgnoresSmallDifferences() {
        assertEquals(100_000L, steadyEndEpochMs(shownEpochMs = 100_000L, currentEpochMs = 101_500L))
        assertEquals(110_000L, steadyEndEpochMs(shownEpochMs = 100_000L, currentEpochMs = 110_000L))
    }

    @Test
    fun `no number key reaches the part that counts as watched`() {
        val durationMs = 7_200_000L
        assertEquals(0L, remoteSeekTenthTargetMs(0, durationMs))
        assertEquals(3_600_000L, remoteSeekTenthTargetMs(5, durationMs))
        assertEquals(5_760_000L, remoteSeekTenthTargetMs(8, durationMs))
        assertEquals(6_408_000L, remoteSeekTenthTargetMs(9, durationMs))
    }
}
