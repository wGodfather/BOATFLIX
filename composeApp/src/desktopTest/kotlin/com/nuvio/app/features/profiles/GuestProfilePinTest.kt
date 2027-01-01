package com.nuvio.app.features.profiles

import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.core.storage.DesktopStorage
import com.nuvio.app.features.downloads.DownloadItem
import com.nuvio.app.features.downloads.DownloadStatus
import com.nuvio.app.features.downloads.DownloadsCodec
import com.nuvio.app.features.downloads.DownloadsStorage
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Without an account the PIN used to be sent to a server that does not exist, so it could never be set. */
class GuestProfilePinTest {
    // Writes profile data, so it only runs on the test data directory.
    private val usesTestData = System.getProperty(DesktopStorage.DATA_DIR_PROPERTY) != null

    @BeforeTest
    fun startAsGuest() {
        assumeTrue(usesTestData)
        ProfileRepository.clearInMemory()
        AuthRepository.signInAnonymously()
        runBlocking {
            ProfileRepository.createProfile(name = "One", avatarColorHex = PROFILE_COLORS[0])
            ProfileRepository.createProfile(name = "Two", avatarColorHex = PROFILE_COLORS[1])
            ProfileRepository.switchToProfile(1)
        }
    }

    @AfterTest
    fun clearGuestData() {
        if (usesTestData) runBlocking { AuthRepository.signOut() }
    }

    private fun profile(index: Int) = ProfileRepository.state.value.profiles.single { it.profileIndex == index }

    @Test
    fun aPinIsSetCheckedAndRemovedOnThisDevice() = runBlocking {
        assertTrue(ProfileRepository.setPin(profileIndex = 2, pin = "2580").unlocked)
        assertTrue(profile(2).pinEnabled)
        assertFalse(profile(1).pinEnabled)
        assertFalse("2580" in ProfilePinCacheStorage.loadPayload(2).orEmpty())

        assertFalse(ProfileRepository.verifyPin(2, "0000").unlocked)
        assertTrue(ProfileRepository.verifyPin(2, "2580").unlocked)

        assertFalse(ProfileRepository.clearPin(2, currentPin = "1111").unlocked)
        assertTrue(profile(2).pinEnabled)
        assertTrue(ProfileRepository.clearPin(2, currentPin = "2580").unlocked)
        assertFalse(profile(2).pinEnabled)
        assertEquals(null, ProfilePinCacheStorage.loadPayload(2))
    }

    @Test
    fun theLockSurvivesARestartAndEditingAProfile() = runBlocking {
        ProfileRepository.setPin(profileIndex = 2, pin = "2580")

        ProfileRepository.updateProfile(profileIndex = 2, name = "Renamed", avatarColorHex = PROFILE_COLORS[2])
        ProfileRepository.updateProfile(profileIndex = 1, name = "Uno", avatarColorHex = PROFILE_COLORS[0])
        assertTrue(profile(2).pinEnabled)

        ProfileRepository.clearInMemory()
        assertTrue(ProfileRepository.loadCachedProfiles())
        assertTrue(profile(2).pinEnabled)
        assertTrue(ProfileRepository.verifyPin(2, "2580").unlocked)
    }

    @Test
    fun afterFiveWrongPinsEvenTheRightOneHasToWait() = runBlocking {
        ProfileRepository.setPin(profileIndex = 2, pin = "2580")

        repeat(4) { assertEquals(0, ProfileRepository.verifyPin(2, "000$it").retryAfterSeconds) }
        assertEquals(30, ProfileRepository.verifyPin(2, "9999").retryAfterSeconds)

        val early = ProfileRepository.verifyPin(2, "2580")
        assertFalse(early.unlocked)
        assertTrue(early.retryAfterSeconds in 1..30)
    }

    @Test
    fun theNextProfileDoesNotInheritTheDownloadsOfADeletedLockedOne() = runBlocking {
        val folder = Files.createTempDirectory("boatflix-locked").toFile()
        val secret = File(folder, "Secret.mkv").apply { writeText("film") }
        val shared = File(folder, "Shared.mkv").apply { writeText("film") }
        DownloadsStorage.savePayload(1, DownloadsCodec.encodeItems(listOf(finished(shared))))
        DownloadsStorage.savePayload(2, DownloadsCodec.encodeItems(listOf(finished(secret), finished(shared))))
        ProfileRepository.setPin(profileIndex = 2, pin = "2580")

        ProfileRepository.deleteProfile(2)
        ProfileRepository.createProfile(name = "New", avatarColorHex = PROFILE_COLORS[1])

        assertEquals(2, ProfileRepository.state.value.profiles.last().profileIndex)
        assertEquals(emptyList(), DownloadsCodec.decodeItemsOrNull(DownloadsStorage.loadPayload(2).orEmpty()))
        assertFalse(secret.exists())
        assertTrue(shared.exists(), "the other profile lists this file too")
        folder.deleteRecursively()
        DownloadsStorage.savePayload(1, DownloadsCodec.encodeItems(emptyList()))
    }

    private fun finished(file: File) = DownloadItem(
        id = file.name, contentType = "movie", parentMetaId = "tt1", parentMetaType = "movie", videoId = "tt1",
        title = file.name, streamTitle = file.name, providerName = "BOAT", sourceUrl = "https://example.invalid/f.mkv",
        fileName = file.name, status = DownloadStatus.Completed, createdAtEpochMs = 1, updatedAtEpochMs = 1,
        localFileUri = file.toURI().toString(), downloadedBytes = 4, totalBytes = 4, downloadDirectory = file.parent,
    )

    @Test
    fun aLockWhosePinIsGoneDoesNotKeepTheViewerOut() = runBlocking {
        ProfileRepository.setPin(profileIndex = 2, pin = "2580")
        ProfilePinCacheStorage.removePayload(2)

        assertTrue(ProfileRepository.verifyPin(2, "0000").unlocked)
        assertFalse(profile(2).pinEnabled)
    }

    @Test
    fun aNewProfileDoesNotInheritTheLockOfADeletedOne() = runBlocking {
        ProfileRepository.setPin(profileIndex = 2, pin = "2580")
        ProfileRepository.deleteProfile(2)
        ProfileRepository.createProfile(name = "Three", avatarColorHex = PROFILE_COLORS[2])

        assertFalse(profile(2).pinEnabled)
        assertTrue(ProfileRepository.verifyPin(2, "0000").unlocked)
    }
}
