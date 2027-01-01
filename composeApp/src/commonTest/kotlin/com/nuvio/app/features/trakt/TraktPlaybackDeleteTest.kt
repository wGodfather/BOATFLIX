package com.nuvio.app.features.trakt

import kotlin.test.Test
import kotlin.test.assertEquals

class TraktPlaybackDeleteTest {
    private val rows = listOf(
        TraktPlaybackRow(id = 1L, contentId = "tt1", seasonNumber = 1, episodeNumber = 1),
        TraktPlaybackRow(id = 2L, contentId = "tt1", seasonNumber = 1, episodeNumber = 2),
        TraktPlaybackRow(id = 3L, contentId = "tt2", seasonNumber = 1, episodeNumber = 1),
        TraktPlaybackRow(id = 4L, contentId = "tt3"),
        TraktPlaybackRow(id = null, contentId = "tt1", seasonNumber = 1, episodeNumber = 1),
    )

    @Test
    fun oneReadOfTheListsCoversEveryEpisodeOfAShow() {
        val targets = (1..60).map { episode -> TraktProgressRemovalTarget("tt1", 1, episode) }
        assertEquals(listOf(1L, 2L), traktPlaybackIdsToDelete(rows, targets))
    }

    @Test
    fun anEpisodeRemovesOnlyItself() {
        assertEquals(listOf(2L), traktPlaybackIdsToDelete(rows, listOf(TraktProgressRemovalTarget("tt1", 1, 2))))
    }

    @Test
    fun aTitleWithoutEpisodeRemovesAllOfIt() {
        assertEquals(listOf(4L), traktPlaybackIdsToDelete(rows, listOf(TraktProgressRemovalTarget("tt3"))))
        assertEquals(listOf(1L, 2L), traktPlaybackIdsToDelete(rows, listOf(TraktProgressRemovalTarget("tt1"))))
    }
}
