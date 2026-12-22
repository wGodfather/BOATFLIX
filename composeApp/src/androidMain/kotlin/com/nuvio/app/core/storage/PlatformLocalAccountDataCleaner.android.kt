package com.nuvio.app.core.storage

import android.content.Context
import androidx.work.WorkManager

internal actual object PlatformLocalAccountDataCleaner {
    private val preferenceNames = listOf(
        "nuvio_addons",
        "nuvio_library",
        "nuvio_library_display_settings",
        "nuvio_home_catalog_settings",
        "nuvio_profile_cache",
        "nuvio_avatar_cache",
        "nuvio_profile_pin_cache",
        "nuvio_poster_card_style",
        "nuvio_debrid_settings",
        "nuvio_mdblist_settings",
        "nuvio_mdblist_auth",
        "nuvio_mdblist_sync",
        "nuvio_auth",
        "nuvio_trakt_auth",
        "nuvio_simkl_auth",
        "nuvio_simkl_sync",
        "nuvio_trakt_library",
        "nuvio_trakt_settings",
        "nuvio_watched",
        "nuvio_stream_link_cache",
        "nuvio_stream_badge_settings",
        "nuvio_continue_watching_preferences",
        "nuvio_cw_enrichment",
        "nuvio_episode_release_notifications",
        "nuvio_episode_release_notifications_platform",
        "nuvio_watch_progress",
        "nuvio_discover_selection",
        "nuvio_collection_mobile_settings",
        "nuvio_collections",
        "nuvio_plugins",
        "nuvio_member_access",
    )

    // These also hold device-level keys (app language, playback brightness); only
    // profile-scoped keys are removed from them.
    private val profileScopedKeyPreferenceNames = listOf(
        "nuvio_theme_settings",
        "nuvio_player_settings",
        "nuvio_meta_screen_settings",
        "nuvio_season_view_mode",
        "nuvio_search_history",
        "nuvio_card_depth_style",
        "nuvio_custom_poster_url",
        "nuvio_binge_group_cache",
        "nuvio_player_track_preferences",
        "nuvio_tmdb_settings",
        "nuvio_trakt_comments",
        "nuvio_resume_prompt",
        "torrent_settings",
    )

    private var appContext: Context? = null

    fun initialize(context: Context) {
        appContext = context.applicationContext
    }

    actual fun wipe() {
        val context = appContext ?: return
        preferenceNames.forEach { name ->
            context.getSharedPreferences(name, Context.MODE_PRIVATE)
                .edit()
                .clear()
                .apply()
        }
        profileScopedKeyPreferenceNames.forEach { name ->
            val preferences = context.getSharedPreferences(name, Context.MODE_PRIVATE)
            val editor = preferences.edit()
            preferences.all.keys
                .filter(::isProfileScopedStorageKey)
                .forEach { key -> editor.remove(key) }
            editor.apply()
        }
        context.filesDir.resolve("nuvio_plugin_scrapers").deleteRecursively()
    }

    actual fun removeProfile(profileId: Int) {
        val context = appContext ?: return
        cancelScheduledNotifications(context, profileId)
        (preferenceNames + profileScopedKeyPreferenceNames).forEach { name ->
            val preferences = context.getSharedPreferences(name, Context.MODE_PRIVATE)
            val keys = preferences.all.keys.filter { key -> isStorageKeyOfProfile(key, profileId) }
            if (keys.isEmpty()) return@forEach
            val editor = preferences.edit()
            keys.forEach { key -> editor.remove(key) }
            editor.apply()
        }
        context.filesDir.resolve("nuvio_plugin_scrapers").resolve(profileId.toString()).deleteRecursively()
    }

    /** Once the stored ids are gone nothing could cancel these any more (see EpisodeReleaseNotificationPlatform). */
    private fun cancelScheduledNotifications(context: Context, profileId: Int) {
        val requestIds = context
            .getSharedPreferences("nuvio_episode_release_notifications_platform", Context.MODE_PRIVATE)
            .getStringSet("scheduled_episode_release_ids_$profileId", null)
            .orEmpty()
        if (requestIds.isEmpty()) return
        runCatching {
            val workManager = WorkManager.getInstance(context)
            requestIds.forEach { id -> workManager.cancelUniqueWork("episode_release_notifications:$id") }
        }
    }
}
