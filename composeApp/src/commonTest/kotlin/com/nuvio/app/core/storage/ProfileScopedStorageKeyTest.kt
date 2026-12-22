package com.nuvio.app.core.storage

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ProfileScopedStorageKeyTest {
    @Test
    fun recognisesOnlyKeysScopedToAProfile() {
        assertTrue(isProfileScopedStorageKey("selected_theme_1"))
        assertTrue(isProfileScopedStorageKey("next_episode_threshold_percent_v2_6"))
        assertFalse(isProfileScopedStorageKey("selected_app_language"))
        assertFalse(isProfileScopedStorageKey("pending_external_playback"))
        assertFalse(isProfileScopedStorageKey("subtitle_bold_99"))
        assertFalse(isProfileScopedStorageKey("_1"))
    }

    @Test
    fun matchesOnlyTheKeysOfTheGivenProfile() {
        assertTrue(isStorageKeyOfProfile("library_payload_1", 1))
        assertTrue(isStorageKeyOfProfile("default_addon_seeded_3", 3))
        assertTrue(isStorageKeyOfProfile("subtitle_type|tt1:1:2_3", 3))
        assertTrue(isStorageKeyOfProfile("profile.3", 3))
        assertTrue(isStorageKeyOfProfile("scraper_code_3_ab12", 3))

        assertFalse(isStorageKeyOfProfile("library_payload_11", 1))
        assertFalse(isStorageKeyOfProfile("library_payload_1", 11))
        assertFalse(isStorageKeyOfProfile("profile.13", 3))
        assertFalse(isStorageKeyOfProfile("scraper_code_1_ab12", 3))
        assertFalse(isStorageKeyOfProfile("scraper_code_13_ab12", 1))
        assertFalse(isStorageKeyOfProfile("selected_app_language", 1))
        // Shared by all profiles; the number belongs to the scraper id.
        assertFalse(isStorageKeyOfProfile("settings_scraper_3", 3))
    }
}
