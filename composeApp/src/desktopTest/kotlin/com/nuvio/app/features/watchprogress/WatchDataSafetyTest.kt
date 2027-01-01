package com.nuvio.app.features.watchprogress

import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.core.storage.DesktopStorage
import com.nuvio.app.core.storage.LocalAccountDataCleaner
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.library.LibraryItem
import com.nuvio.app.features.library.LibraryRepository
import com.nuvio.app.features.notifications.EpisodeReleaseNotificationsRepository
import com.nuvio.app.features.player.PlayerPlaybackSnapshot
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.watched.WatchedRepository
import com.nuvio.app.features.watching.application.WatchingActions
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import kotlin.concurrent.thread
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Runs the real repositories on the test data directory. */
class WatchDataSafetyTest {
    private val usesTestData = System.getProperty(DesktopStorage.DATA_DIR_PROPERTY) != null
    private val progressStore get() = DesktopStorage.store("nuvio_watch_progress")
    private val notificationStore get() = DesktopStorage.store("nuvio_episode_release_notifications")

    @BeforeTest
    fun startAsGuest() {
        assumeTrue(usesTestData)
        LocalAccountDataCleaner.wipe()
        AuthRepository.signInAnonymously()
        runBlocking { createProfile("One") }
    }

    @AfterTest
    fun clearGuestData() {
        if (!usesTestData) return
        runBlocking { AuthRepository.signOut() }
    }

    @Test
    fun a_removed_series_does_not_come_back_as_up_next_until_it_is_undone() {
        play("tt100", episode = 1, percent = 95)
        play("tt100", episode = 2, percent = 30)
        val card = WatchProgressRepository.continueWatching().single().toContinueWatchingItem()
        assertEquals(2, card.episodeNumber)
        val seedKey = nextUpDismissKey("tt100", 1, 1)

        val removal = removeFromContinueWatching(card)

        assertTrue(WatchProgressRepository.continueWatching().isEmpty())
        assertTrue(seedKey in dismissedKeys())
        assertTrue(WatchedRepository.isWatched("tt100", "series", 1, 1))

        undoContinueWatchingRemoval(removal)

        val restored = WatchProgressRepository.continueWatching().single()
        assertEquals(card.videoId, restored.videoId)
        assertEquals(card.resumePositionMs, restored.lastPositionMs)
        assertFalse(seedKey in dismissedKeys())
    }

    @Test
    fun a_film_marked_as_watched_leaves_continue_watching() = runBlocking {
        play("tt200", episode = null, percent = 40)
        assertEquals(1, WatchProgressRepository.continueWatching().size)
        val film = MetaPreview(id = "tt200", type = "movie", name = "Film")

        WatchingActions.togglePosterWatched(film)

        assertTrue(WatchedRepository.isWatched("tt200", "movie"))
        assertTrue(WatchProgressRepository.continueWatching().isEmpty())

        play("tt200", episode = null, percent = 20)
        WatchingActions.togglePosterWatched(film)
        assertFalse(WatchedRepository.isWatched("tt200", "movie"))
        assertEquals(1, WatchProgressRepository.continueWatching().size)
    }

    @Test
    fun the_regular_save_marks_a_finished_episode_once() {
        play("tt300", episode = 1, percent = 91)
        val markedAt = WatchedRepository.uiState.value.items.single().markedAtEpochMs
        repeat(3) {
            Thread.sleep(5)
            play("tt300", episode = 1, percent = 92 + it)
        }
        assertEquals(markedAt, WatchedRepository.uiState.value.items.single().markedAtEpochMs)
    }

    @Test
    fun simultaneous_saves_leave_the_newest_state_on_disk() {
        val threads = (1..4).map { show ->
            thread { (1..12).forEach { episode -> play("tt40$show", episode, percent = 30) } }
        }
        threads.forEach(Thread::join)

        val stored = WatchProgressCodec.decodeEntries(assertNotNull(progressStore.getString("watch_progress_1")))
        val inMemory = WatchProgressRepository.exportBackupEntries(profileId = 1)
        assertEquals(48, inMemory.size)
        assertEquals(inMemory.mapTo(mutableSetOf()) { it.videoId }, stored.mapTo(mutableSetOf()) { it.videoId })
    }

    @Test
    fun a_damaged_history_is_set_aside_before_the_first_save() = runBlocking {
        createProfile("Two")
        ProfileRepository.switchToProfile(2)
        progressStore.putString("watch_progress_1", "{\"entries\":[{broken")
        ProfileRepository.switchToProfile(1)

        play("tt500", episode = null, percent = 30)

        assertEquals("{\"entries\":[{broken", progressStore.getString("watch_progress_damaged_1"))
        val stored = WatchProgressCodec.decodeEntries(assertNotNull(progressStore.getString("watch_progress_1")))
        assertEquals(listOf("tt500"), stored.map { it.videoId })
    }

    @Test
    fun switching_profiles_keeps_each_profiles_own_notification_switch() = runBlocking {
        createProfile("Two")
        ProfileRepository.switchToProfile(2)
        LibraryRepository.save(series("tt602"))
        ProfileRepository.switchToProfile(1)
        LibraryRepository.save(series("tt601"))
        delay(300)
        notificationStore.putString("episode_release_notifications_1", "{\"enabled\":true}")
        notificationStore.putString("episode_release_notifications_2", "{\"enabled\":false}")
        EpisodeReleaseNotificationsRepository.onProfileChanged()
        assertTrue(EpisodeReleaseNotificationsRepository.uiState.value.isEnabled)

        ProfileRepository.switchToProfile(2)
        delay(500)
        assertFalse(EpisodeReleaseNotificationsRepository.uiState.value.isEnabled)

        ProfileRepository.switchToProfile(1)
        delay(500)
        assertTrue(EpisodeReleaseNotificationsRepository.uiState.value.isEnabled)
    }

    private fun dismissedKeys() = ContinueWatchingPreferencesRepository.uiState.value.dismissedNextUpKeys

    private suspend fun createProfile(name: String) =
        ProfileRepository.createProfile(name = name, avatarColorHex = "#1E88E5")

    private fun series(id: String) =
        LibraryItem(id = id, type = "series", name = "Show $id", savedAtEpochMs = 1L)

    /** The local save the player makes while it runs. Title and pictures are set, so nothing is looked up. */
    private fun play(contentId: String, episode: Int?, percent: Int) {
        val type = if (episode == null) "movie" else "series"
        WatchProgressRepository.upsertPlaybackProgress(
            session = WatchProgressPlaybackSession(
                profileId = ProfileRepository.activeProfileId,
                contentType = type,
                parentMetaId = contentId,
                parentMetaType = type,
                videoId = if (episode == null) contentId else "$contentId:1:$episode",
                title = "Title of $contentId",
                poster = "https://example.com/poster.jpg",
                background = "https://example.com/background.jpg",
                seasonNumber = episode?.let { 1 },
                episodeNumber = episode,
            ),
            snapshot = PlayerPlaybackSnapshot(
                isLoading = false,
                isPlaying = true,
                durationMs = 3_000_000L,
                positionMs = percent * 30_000L,
            ),
            syncRemote = false,
        )
    }
}
