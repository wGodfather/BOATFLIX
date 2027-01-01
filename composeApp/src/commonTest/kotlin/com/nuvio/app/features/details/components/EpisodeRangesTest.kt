package com.nuvio.app.features.details.components

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class EpisodeRangesTest {
    @Test
    fun `an ordinary season has no ranges`() {
        assertTrue(episodeRanges((1..60).toList()).isEmpty())
    }

    @Test
    fun `a long season is split into ranges of fifty`() {
        val ranges = episodeRanges((1..1101).toList())

        assertEquals(23, ranges.size)
        assertEquals(EpisodeRange(startIndex = 0, label = "1–50"), ranges.first())
        assertEquals(EpisodeRange(startIndex = 50, label = "51–100"), ranges[1])
        assertEquals(EpisodeRange(startIndex = 1100, label = "1101"), ranges.last())
    }

    @Test
    fun `labels follow the real episode numbers and fall back to the position`() {
        val numbers: List<Int?> = (201..270).toList() + listOf(null, null)
        val ranges = episodeRanges(numbers)

        assertEquals("201–250", ranges[0].label)
        assertEquals("51–72", ranges[1].label)
    }
}
