package com.nuvio.app.features.notifications

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class EpisodeReleaseNotificationIdsTest {
    @Test
    fun notificationsOfAShowThatCouldNotBeLoadedStayScheduled() {
        val offline = id(profileId = 1, contentId = "tt1")
        val loaded = id(profileId = 1, contentId = "tt2")
        val otherProfile = id(profileId = 11, contentId = "tt1")

        val kept = keptNotificationIds(
            scheduledIds = setOf(offline, loaded, otherProfile),
            keepIdPrefixes = setOf(episodeReleaseNotificationIdPrefix(1, "series", "tt1")),
        )

        assertEquals(setOf(offline), kept)
    }

    @Test
    fun withoutFailuresEverythingIsScheduledAnew() {
        assertTrue(keptNotificationIds(setOf(id(1, "tt1")), emptySet()).isEmpty())
    }

    private fun id(profileId: Int, contentId: String) = buildEpisodeReleaseNotificationId(
        profileId = profileId,
        contentType = "series",
        contentId = contentId,
        episodeId = "$contentId:1:1",
        releaseDateIso = "2027-02-01",
    )
}
