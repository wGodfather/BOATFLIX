package com.nuvio.app.features.downloads

import com.nuvio.app.core.storage.DesktopStorage
import com.nuvio.app.features.profiles.ProfileRepository
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assume.assumeTrue
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

class DownloadsProfileSwitchTest {
    // Writes the stored download lists, so it only runs on the test data directory.
    private val usesTestData = System.getProperty(DesktopStorage.DATA_DIR_PROPERTY) != null
    private val store get() = DesktopStorage.store("nuvio_downloads")

    private fun paused(id: String) = DownloadItem(
        id = id, contentType = "movie", parentMetaId = id, parentMetaType = "movie", videoId = id,
        title = "Film", streamTitle = "Film.2160p", providerName = "BOAT", sourceUrl = "https://example.invalid/f.mkv",
        fileName = "Film_$id.mkv", status = DownloadStatus.Paused, createdAtEpochMs = 1, updatedAtEpochMs = 1,
    )

    private fun save(profileId: Int, vararg ids: String) =
        DownloadsStorage.savePayload(profileId, """{"items":${Json.encodeToString(ids.map(::paused))}}""")

    private fun stored(profileId: Int): List<String>? =
        DownloadsStorage.loadPayload(profileId)?.let(::decodeStoredDownloadItemsOrNull)?.map { it.id }

    @BeforeTest fun requireTestData() = assumeTrue(usesTestData)

    @AfterTest fun clearLists() {
        if (!usesTestData) return
        store.removeAll(listOf("downloads_1", "downloads_2"))
        ProfileRepository.clearInMemory()
        DownloadsRepository.onProfileChanged()
    }

    @Test fun aSaveBetweenTheProfileSwitchAndTheReloadStaysWithTheListsOwnProfile() {
        save(1, "one")
        save(2, "two", "three")
        runBlocking { ProfileRepository.switchToProfile(2) }
        assertEquals(listOf("two", "three"), DownloadsRepository.uiState.value.items.map { it.id })

        // The active profile is 1 from here on, while the list in memory is still the one of profile 2.
        ProfileRepository.clearInMemory()
        assertEquals(1, ProfileRepository.activeProfileId)
        DownloadsRepository.cancelDownload("two")

        assertEquals(listOf("one"), stored(1), "the other profile's list is untouched")
        assertEquals(listOf("three"), stored(2))
        DownloadsRepository.onProfileChanged()
        assertEquals(listOf("one"), DownloadsRepository.uiState.value.items.map { it.id })
    }
}
