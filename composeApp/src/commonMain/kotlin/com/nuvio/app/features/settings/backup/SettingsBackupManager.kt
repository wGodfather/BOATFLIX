package com.nuvio.app.features.settings.backup

import co.touchlab.kermit.Logger
import com.nuvio.app.core.poster.CustomPosterUrlRepository
import com.nuvio.app.core.poster.CustomPosterUrlStorage
import com.nuvio.app.core.sync.PROFILE_DEBRID_SETTINGS_FEATURE
import com.nuvio.app.core.sync.PROFILE_MDBLIST_SETTINGS_FEATURE
import com.nuvio.app.core.sync.PROFILE_PLAYER_SETTINGS_FEATURE
import com.nuvio.app.core.sync.PROFILE_TMDB_SETTINGS_FEATURE
import com.nuvio.app.core.sync.ProfileSettingsSync
import com.nuvio.app.core.sync.preservingLocalProfileCredentials
import com.nuvio.app.core.ui.CardDepthStyleRepository
import com.nuvio.app.core.ui.CardDepthStyleStorage
import com.nuvio.app.core.ui.PosterCardStyleRepository
import com.nuvio.app.core.ui.PosterCardStyleStorage
import com.nuvio.app.features.collection.CollectionMobileSettingsRepository
import com.nuvio.app.features.collection.CollectionMobileSettingsStorage
import com.nuvio.app.features.debrid.DebridSettingsRepository
import com.nuvio.app.features.debrid.DebridSettingsStorage
import com.nuvio.app.features.details.MetaScreenSettingsRepository
import com.nuvio.app.features.details.MetaScreenSettingsStorage
import com.nuvio.app.features.home.HomeRepository
import com.nuvio.app.features.mdblist.MdbListMetadataService
import com.nuvio.app.features.mdblist.MdbListSettingsRepository
import com.nuvio.app.features.mdblist.MdbListSettingsStorage
import com.nuvio.app.features.notifications.EpisodeReleaseNotificationsRepository
import com.nuvio.app.features.player.PlayerSettingsRepository
import com.nuvio.app.features.player.PlayerSettingsStorage
import com.nuvio.app.features.settings.ThemeSettingsRepository
import com.nuvio.app.features.settings.ThemeSettingsStorage
import com.nuvio.app.features.streams.StreamBadgeSettingsRepository
import com.nuvio.app.features.streams.StreamBadgeSettingsStorage
import com.nuvio.app.features.tmdb.TmdbSettingsRepository
import com.nuvio.app.features.tmdb.TmdbSettingsStorage
import com.nuvio.app.features.tracking.TrackingSettingsRepository
import com.nuvio.app.features.trakt.TraktCommentsSettings
import com.nuvio.app.features.trakt.TraktCommentsStorage
import com.nuvio.app.features.trakt.TraktSettingsStorage
import com.nuvio.app.features.updater.AppUpdaterPlatform
import com.nuvio.app.features.watchprogress.ContinueWatchingPreferencesRepository
import com.nuvio.app.features.watchprogress.ContinueWatchingPreferencesStorage
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Reads and applies the settings of the active profile through the same storage
 * export/replace functions the account sync uses (ProfileSettingsSync), so a restore
 * behaves like an incoming sync of the same groups.
 */
internal object SettingsBackupManager {
    private val log = Logger.withTag("SettingsBackup")

    /** The file content to save, with credentials already removed. */
    fun createBackupJson(): Pair<String, String> {
        val createdAt = kotlin.time.Clock.System.now().toString()
        val json = encodeSettingsBackup(
            rawSettings = collectCurrentSettings(),
            appVersion = AppUpdaterPlatform.currentVersionName,
            createdAt = createdAt,
        )
        return settingsBackupFileName(createdAt) to json
    }

    /**
     * Applies a decoded backup on the active profile, under the account sync lock so a pull
     * cannot interleave. If applying fails half way, the settings read before the restore are
     * applied again, so a failed restore changes nothing.
     */
    suspend fun restore(envelope: SettingsBackupEnvelope): Boolean =
        ProfileSettingsSync.runLocalSettingsApply { restoreLocked(envelope) }

    private fun restoreLocked(envelope: SettingsBackupEnvelope): Boolean {
        // Credentials are always taken from this snapshot, never from the state during the
        // apply: a replace that failed half way may already have removed them.
        val before = CredentialSnapshot(
            settings = collectCurrentSettings(),
            introDbApiKey = PlayerSettingsStorage.loadIntroDbApiKey(),
        )
        val merged = mergeSettingsForRestore(current = before.settings, backup = envelope.settings)
        return try {
            applySettings(merged, before)
            true
        } catch (error: Throwable) {
            log.e(error) { "Settings restore failed, rolling back" }
            runCatching { applySettings(before.settings, before) }
                .onFailure { rollbackError -> log.e(rollbackError) { "Settings rollback failed" } }
            false
        }
    }

    private class CredentialSnapshot(
        val settings: JsonObject,
        val introDbApiKey: String?,
    ) {
        fun group(key: String): JsonObject = settings[key] as? JsonObject ?: JsonObject(emptyMap())
    }

    /** Current settings as stored, credentials included; they are removed later by the format code. */
    private fun collectCurrentSettings(): JsonObject {
        ensureRepositoriesLoaded()
        return buildJsonObject {
            put("theme_settings", ThemeSettingsStorage.exportToSyncPayload())
            put("poster_card_style_settings_payload", PosterCardStyleStorage.loadPayload().orEmpty().trim())
            put(
                "custom_poster_enabled_screens",
                CustomPosterUrlStorage.loadEnabledScreens()?.joinToString(",").orEmpty(),
            )
            put("card_depth_style_settings_payload", CardDepthStyleStorage.loadPayload().orEmpty().trim())
            put(PROFILE_PLAYER_SETTINGS_FEATURE, PlayerSettingsStorage.exportToSyncPayload())
            put("stream_badge_settings", StreamBadgeSettingsStorage.exportToSyncPayload())
            put(PROFILE_DEBRID_SETTINGS_FEATURE, DebridSettingsStorage.exportToSyncPayload())
            put(PROFILE_TMDB_SETTINGS_FEATURE, TmdbSettingsStorage.exportToSyncPayload())
            put(PROFILE_MDBLIST_SETTINGS_FEATURE, MdbListSettingsStorage.exportToSyncPayload())
            put("meta_screen_settings_payload", MetaScreenSettingsStorage.loadPayload().orEmpty().trim())
            put(
                "collection_mobile_settings_payload",
                CollectionMobileSettingsStorage.loadPayload().orEmpty().trim(),
            )
            put(
                "continue_watching_settings_payload",
                ContinueWatchingPreferencesStorage.loadPayload().orEmpty().trim(),
            )
            put("trakt_settings_payload", TraktSettingsStorage.loadPayload().orEmpty().trim())
            put("trakt_comments_settings", TraktCommentsStorage.exportToSyncPayload())
            put(
                "notifications_settings",
                buildJsonObject {
                    put(
                        NOTIFICATIONS_EPISODE_RELEASE_KEY,
                        EpisodeReleaseNotificationsRepository.uiState.value.isEnabled,
                    )
                },
            )
        }
    }

    /**
     * Mirrors ProfileSettingsSync.applyRemoteBlob for the groups a backup carries, except that
     * local credentials come from [credentials] instead of the live storage.
     */
    private fun applySettings(settings: JsonObject, credentials: CredentialSnapshot) {
        settings.objectOf("theme_settings")?.let {
            ThemeSettingsStorage.replaceFromSyncPayload(it)
            ThemeSettingsRepository.onProfileChanged()
        }

        settings.stringOf("poster_card_style_settings_payload")?.let {
            PosterCardStyleStorage.savePayload(it)
            PosterCardStyleRepository.onProfileChanged()
        }

        settings.stringOf("custom_poster_enabled_screens")?.let { screens ->
            val keys = screens.takeIf { it.isNotBlank() }?.split(",")?.toSet()
            CustomPosterUrlStorage.saveEnabledScreens(keys)
            CustomPosterUrlRepository.onProfileChanged()
            HomeRepository.applyCurrentSettings()
        }

        settings.stringOf("card_depth_style_settings_payload")?.let {
            CardDepthStyleStorage.savePayload(it)
            CardDepthStyleRepository.onProfileChanged()
        }

        settings.objectOf(PROFILE_PLAYER_SETTINGS_FEATURE)?.let { player ->
            PlayerSettingsStorage.replaceFromSyncPayload(
                preservingLocalProfileCredentials(
                    PROFILE_PLAYER_SETTINGS_FEATURE,
                    player,
                    credentials.group(PROFILE_PLAYER_SETTINGS_FEATURE),
                ),
            )
            credentials.introDbApiKey?.let(PlayerSettingsStorage::saveIntroDbApiKey)
            PlayerSettingsRepository.onProfileChanged()
        }

        settings.objectOf("stream_badge_settings")?.let {
            StreamBadgeSettingsStorage.replaceFromSyncPayload(it)
            StreamBadgeSettingsRepository.onProfileChanged()
        }

        settings.objectOf(PROFILE_DEBRID_SETTINGS_FEATURE)?.let {
            DebridSettingsStorage.replaceFromSyncPayload(
                preservingLocalProfileCredentials(
                    PROFILE_DEBRID_SETTINGS_FEATURE,
                    it,
                    credentials.group(PROFILE_DEBRID_SETTINGS_FEATURE),
                ),
            )
            DebridSettingsRepository.onProfileChanged()
        }

        settings.objectOf(PROFILE_TMDB_SETTINGS_FEATURE)?.let {
            TmdbSettingsStorage.replaceFromSyncPayload(
                preservingLocalProfileCredentials(
                    PROFILE_TMDB_SETTINGS_FEATURE,
                    it,
                    credentials.group(PROFILE_TMDB_SETTINGS_FEATURE),
                ),
            )
            TmdbSettingsRepository.onProfileChanged()
        }

        settings.objectOf(PROFILE_MDBLIST_SETTINGS_FEATURE)?.let {
            MdbListSettingsStorage.replaceFromSyncPayload(
                preservingLocalProfileCredentials(
                    PROFILE_MDBLIST_SETTINGS_FEATURE,
                    it,
                    credentials.group(PROFILE_MDBLIST_SETTINGS_FEATURE),
                ),
            )
            MdbListMetadataService.clearCache()
            MdbListSettingsRepository.onProfileChanged()
        }

        settings.stringOf("meta_screen_settings_payload")?.let {
            MetaScreenSettingsStorage.savePayload(it)
            MetaScreenSettingsRepository.onProfileChanged()
        }

        settings.stringOf("collection_mobile_settings_payload")?.let {
            CollectionMobileSettingsStorage.savePayload(it)
            CollectionMobileSettingsRepository.onProfileChanged()
        }

        settings.stringOf("continue_watching_settings_payload")?.let {
            ContinueWatchingPreferencesStorage.savePayload(it)
            ContinueWatchingPreferencesRepository.onProfileChanged()
        }

        settings.stringOf("trakt_settings_payload")?.let {
            TraktSettingsStorage.savePayload(it)
            TrackingSettingsRepository.onProfileChanged()
        }

        settings.objectOf("trakt_comments_settings")?.let {
            TraktCommentsStorage.replaceFromSyncPayload(it)
            TraktCommentsSettings.onProfileChanged()
        }

        settings.objectOf("notifications_settings")
            ?.let { (it[NOTIFICATIONS_EPISODE_RELEASE_KEY] as? JsonPrimitive)?.booleanOrNull }
            ?.let(EpisodeReleaseNotificationsRepository::applyFromSyncEnabled)
    }

    private fun ensureRepositoriesLoaded() {
        ThemeSettingsRepository.ensureLoaded()
        PosterCardStyleRepository.ensureLoaded()
        CustomPosterUrlRepository.ensureLoaded()
        CardDepthStyleRepository.ensureLoaded()
        PlayerSettingsRepository.ensureLoaded()
        StreamBadgeSettingsRepository.ensureLoaded()
        DebridSettingsRepository.ensureLoaded()
        TmdbSettingsRepository.ensureLoaded()
        MdbListSettingsRepository.ensureLoaded()
        MetaScreenSettingsRepository.ensureLoaded()
        CollectionMobileSettingsRepository.ensureLoaded()
        ContinueWatchingPreferencesRepository.ensureLoaded()
        TrackingSettingsRepository.ensureLoaded()
        TraktCommentsSettings.ensureLoaded()
        EpisodeReleaseNotificationsRepository.ensureLoaded()
    }

    private fun JsonObject.objectOf(key: String): JsonObject? = this[key] as? JsonObject

    private fun JsonObject.stringOf(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    private const val NOTIFICATIONS_EPISODE_RELEASE_KEY = "episode_release_alerts_enabled"
}
