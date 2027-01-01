package com.nuvio.app.features.settings.backup

import co.touchlab.kermit.Logger
import com.nuvio.app.core.build.AppFeaturePolicy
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
import com.nuvio.app.features.addons.AddAddonResult
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.collection.CollectionMobileSettingsRepository
import com.nuvio.app.features.collection.CollectionMobileSettingsStorage
import com.nuvio.app.features.collection.CollectionRepository
import com.nuvio.app.features.debrid.DebridSettingsRepository
import com.nuvio.app.features.debrid.DebridSettingsStorage
import com.nuvio.app.features.details.MetaScreenSettingsRepository
import com.nuvio.app.features.details.MetaScreenSettingsStorage
import com.nuvio.app.features.home.HomeCatalogSettingsRepository
import com.nuvio.app.features.home.HomeCatalogSettingsStorage
import com.nuvio.app.features.home.HomeRepository
import com.nuvio.app.features.library.LibraryRepository
import com.nuvio.app.features.mdblist.MdbListMetadataService
import com.nuvio.app.features.mdblist.MdbListSettingsRepository
import com.nuvio.app.features.mdblist.MdbListSettingsStorage
import com.nuvio.app.features.notifications.EpisodeReleaseNotificationsRepository
import com.nuvio.app.features.p2p.P2pSettingsRepository
import com.nuvio.app.features.player.PlayerSettingsRepository
import com.nuvio.app.features.player.PlayerSettingsStorage
import com.nuvio.app.features.plugins.AddPluginRepositoryResult
import com.nuvio.app.features.plugins.PluginRepository
import com.nuvio.app.features.profiles.ProfileRepository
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
import com.nuvio.app.features.watched.WatchedRepository
import com.nuvio.app.features.watchprogress.ContinueWatchingPreferencesRepository
import com.nuvio.app.features.watchprogress.ContinueWatchingPreferencesStorage
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal class SettingsBackupFile(
    val name: String,
    val content: String,
    val summary: SettingsBackupSummary,
)

/**
 * Reads and applies the settings of the active profile through the same storage
 * export/replace functions the account sync uses (ProfileSettingsSync), so a restore
 * behaves like an incoming sync of the same groups. Library, history, progress and collections are merged
 * by their own repositories, always with what is stored on this device and never with a tracker's lists.
 */
internal object SettingsBackupManager {
    private val log = Logger.withTag("SettingsBackup")

    /** Not the caller's scope: leaving the settings page must not stop a restore between two addons. */
    private val restoreScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** The file to save, with credentials already removed. */
    fun createBackup(): SettingsBackupFile {
        val createdAt = kotlin.time.Clock.System.now().toString()
        val settings = collectCurrentSettings()
        val data = sanitizeDataForBackup(
            data = collectCurrentData(ProfileRepository.activeProfileId),
            privateHosts = setOfNotNull(hostOfLink(CustomPosterUrlRepository.pattern.value)),
        )
        val json = encodeSettingsBackup(
            rawSettings = settings,
            appVersion = AppUpdaterPlatform.currentVersionName,
            createdAt = createdAt,
            data = data,
        )
        check(json.encodeToByteArray().size <= SETTINGS_BACKUP_MAX_BYTES) { "Backup file too large" }
        return SettingsBackupFile(
            name = settingsBackupFileName(createdAt),
            content = json,
            summary = data.summary(),
        )
    }

    private fun collectCurrentData(profileId: Int): SettingsBackupData {
        AddonRepository.initialize()
        CollectionRepository.initialize()
        return SettingsBackupData(
            library = LibraryRepository.exportBackupItems(profileId),
            watched = WatchedRepository.exportBackupItems(profileId),
            watchProgress = WatchProgressRepository.exportBackupEntries(profileId),
            collections = Json.parseToJsonElement(CollectionRepository.exportToJson()) as JsonArray,
            addons = AddonRepository.uiState.value.addons.map { addon ->
                SettingsBackupAddon(url = addon.manifestUrl, name = addon.userSetName, enabled = addon.enabled)
            },
            pluginRepositories = if (AppFeaturePolicy.pluginsEnabled) {
                PluginRepository.initialize()
                PluginRepository.uiState.value.repositories.map { it.manifestUrl }
            } else {
                emptyList()
            },
        )
    }

    /**
     * Applies a decoded backup on the active profile, under the account sync lock so a pull
     * cannot interleave. If applying fails half way, the settings read before the restore are
     * applied again and the merged items are taken back, so a failed restore changes nothing.
     *
     * Addons and plugin repositories come last, outside that guarantee: each one is installed from the
     * network like a new one, and one that fails is counted without undoing the rest.
     *
     * Returns what was added or updated, or null if the restore failed.
     */
    suspend fun restore(envelope: SettingsBackupEnvelope): SettingsBackupSummary? = restoreScope.async {
        // Settings are written to whichever profile is active, so a switch has to wait until this is done.
        val (profileId, merged) = ProfileRepository.withActiveProfileHeld { profileId ->
            profileId to ProfileSettingsSync.runLocalSettingsApply { restoreLocked(envelope, profileId) }
        }
        merged?.let { installAddresses(envelope.data ?: SettingsBackupData(), profileId, it) }
    }.await()

    private fun restoreLocked(envelope: SettingsBackupEnvelope, profileId: Int): SettingsBackupSummary? {
        // Credentials are always taken from this snapshot, never from the state during the
        // apply: a replace that failed half way may already have removed them.
        val before = CredentialSnapshot(
            settings = collectCurrentSettings(),
            introDbApiKey = PlayerSettingsStorage.loadIntroDbApiKey(),
        )
        val merged = mergeSettingsForRestore(current = before.settings, backup = envelope.settings)
        val merges = mutableListOf<BackupMergeResult>()
        fun track(result: BackupMergeResult): Int {
            merges += result
            return result.changedCount
        }
        return try {
            applySettings(merged, before)
            val data = envelope.data ?: SettingsBackupData()
            SettingsBackupSummary(
                library = track(LibraryRepository.importBackupItems(profileId, data.library)),
                watched = track(WatchedRepository.importBackupItems(profileId, data.watched)),
                watchProgress = track(WatchProgressRepository.importBackupEntries(profileId, data.watchProgress)),
                collections = track(CollectionRepository.importBackupCollections(data.collections)),
                leftOutAddresses = data.leftOutAddresses,
            )
        } catch (error: Throwable) {
            log.e(error) { "Settings restore failed, rolling back" }
            merges.asReversed().forEach { merge ->
                runCatching(merge.undo)
                    .onFailure { rollbackError -> log.e(rollbackError) { "Backup merge rollback failed" } }
            }
            runCatching { applySettings(before.settings, before) }
                .onFailure { rollbackError -> log.e(rollbackError) { "Settings rollback failed" } }
            null
        }
    }

    /**
     * Installs the addons and plugin repositories that are not here yet; installed ones are left as they
     * are. The custom name of an addon is in the file, but the addon repository has no way to set it.
     */
    private suspend fun installAddresses(
        data: SettingsBackupData,
        profileId: Int,
        merged: SettingsBackupSummary,
    ): SettingsBackupSummary {
        var addons = 0
        var pluginRepositories = 0
        var failed = 0
        AddonRepository.initialize()
        data.addons.distinctBy(SettingsBackupAddon::url).forEach { addon ->
            val installed = AddonRepository.uiState.value.addons.any { it.manifestUrl == addon.url }
            if (installed) return@forEach
            val result = if (ProfileRepository.activeProfileId == profileId) {
                runCatching { AddonRepository.addAddon(addon.url) }.getOrNull()
            } else {
                null
            }
            if (result is AddAddonResult.Success) {
                if (!addon.enabled && ProfileRepository.activeProfileId == profileId) AddonRepository.setAddonEnabled(result.manifest.transportUrl, enabled = false)
                addons += 1
            } else {
                failed += 1
            }
        }
        if (AppFeaturePolicy.pluginsEnabled) {
            PluginRepository.initialize()
            data.pluginRepositories.distinct().forEach { url ->
                val installed = PluginRepository.uiState.value.repositories.any { it.manifestUrl == url }
                if (installed) return@forEach
                val result = if (ProfileRepository.activeProfileId == profileId) {
                    runCatching { PluginRepository.addRepository(url) }.getOrNull()
                } else {
                    null
                }
                if (result is AddPluginRepositoryResult.Success) pluginRepositories += 1 else failed += 1
            }
        }
        return merged.copy(
            addons = addons,
            pluginRepositories = pluginRepositories,
            failedAddresses = failed,
        )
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
            put(HOME_LAYOUT_FEATURE_KEY, HomeCatalogSettingsStorage.loadPayload().orEmpty().trim())
            put(P2P_FEATURE_KEY, P2pSettingsRepository.uiState.value.toBackupPayload())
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

        settings.stringOf(HOME_LAYOUT_FEATURE_KEY)?.let(HomeCatalogSettingsRepository::applyBackupPayload)

        settings.objectOf(P2P_FEATURE_KEY)?.let(::applyP2pBackupPayload)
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
        P2pSettingsRepository.ensureLoaded()
    }

    private fun JsonObject.objectOf(key: String): JsonObject? = this[key] as? JsonObject

    private fun JsonObject.stringOf(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    private const val NOTIFICATIONS_EPISODE_RELEASE_KEY = "episode_release_alerts_enabled"
}
