package com.nuvio.app.features.profiles

import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.core.storage.DesktopStorage
import com.nuvio.app.features.debrid.DebridSettingsRepository
import com.nuvio.app.features.search.SearchHistoryRepository
import com.nuvio.app.features.trakt.TraktCommentsSettings
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ProfileDeletionTest {
    // These tests delete account data, so they only run on the test data directory.
    private val usesTestData = System.getProperty(DesktopStorage.DATA_DIR_PROPERTY) != null
    private val addons get() = DesktopStorage.store("nuvio_addons")
    private val p2p get() = DesktopStorage.store("torrent_settings")

    @BeforeTest
    fun startAsGuest() {
        assumeTrue(usesTestData)
        ProfileRepository.clearInMemory()
        AuthRepository.signInAnonymously()
    }

    @AfterTest
    fun clearGuestData() {
        if (!usesTestData) return
        runBlocking { AuthRepository.signOut() }
        p2p.remove("p2p_enabled_2")
    }

    @Test
    fun deleting_the_active_profile_switches_first_and_leaves_nothing_for_the_next_one() = runBlocking {
        createProfile("One")
        createProfile("Two")
        ProfileRepository.switchToProfile(1)
        SearchHistoryRepository.recordSearch("first profile")
        ProfileRepository.switchToProfile(2)
        SearchHistoryRepository.recordSearch("second profile")
        DebridSettingsRepository.setTorboxApiKey("key of the second profile")
        TraktCommentsSettings.setEnabled(false)

        ProfileRepository.deleteProfile(2)

        assertEquals(1, ProfileRepository.activeProfileId)
        assertEquals(1, ProfileRepository.state.value.activeProfile?.profileIndex)
        // Not the deleted profile's state, which the next save would write into profile 1.
        assertEquals(listOf("first profile"), SearchHistoryRepository.uiState.value)

        createProfile("Three")
        assertEquals(listOf(1, 2), ProfileRepository.state.value.profiles.map { it.profileIndex })
        ProfileRepository.switchToProfile(2)
        assertEquals(emptyList(), SearchHistoryRepository.uiState.value)
        assertEquals("", DebridSettingsRepository.snapshot().torboxApiKey)
        assertEquals(true, TraktCommentsSettings.enabled.value)
    }

    @Test
    fun deleting_another_profile_removes_only_its_data() = runBlocking {
        createProfile("One")
        createProfile("Two")
        ProfileRepository.switchToProfile(1)
        addons.putString("addon_enabled_states_1", "first")
        addons.putString("addon_enabled_states_2", "second")
        p2p.putString("p2p_enabled_2", "true")

        ProfileRepository.deleteProfile(2)

        assertEquals(1, ProfileRepository.activeProfileId)
        assertEquals("first", addons.getString("addon_enabled_states_1"))
        assertNull(addons.getString("addon_enabled_states_2"))
        assertNull(p2p.getString("p2p_enabled_2"))
    }

    @Test
    fun a_new_profile_does_not_inherit_what_an_older_version_left_behind() = runBlocking {
        addons.putString("addon_enabled_states_1", "stored before the first profile")
        createProfile("One")
        addons.putString("addon_enabled_states_2", "leftover")
        addons.putString("default_addon_seeded_2", "true")

        createProfile("Two")

        assertEquals("stored before the first profile", addons.getString("addon_enabled_states_1"))
        assertNull(addons.getString("addon_enabled_states_2"))
        assertNull(addons.getString("default_addon_seeded_2"))
    }

    private suspend fun createProfile(name: String) =
        ProfileRepository.createProfile(name = name, avatarColorHex = "#1E88E5")
}
