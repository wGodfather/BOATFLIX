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
}
