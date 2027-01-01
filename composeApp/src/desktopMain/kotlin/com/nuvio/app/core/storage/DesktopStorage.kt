package com.nuvio.app.core.storage

import co.touchlab.kermit.Logger
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.IOException
import java.nio.channels.Channels
import java.nio.channels.FileChannel
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.FileSystemException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.time.Duration
import java.time.Instant
import java.util.Locale
import java.util.Properties
import kotlin.io.path.exists

internal object DesktopStorage {
    private val log = Logger.withTag("DesktopStorage")
    private val json = Json { ignoreUnknownKeys = true }
    private val readRetryBudget = ReadRetryBudget()
    private val stores = mutableMapOf<String, Store>()

    val rootDir: Path by lazy {
        (dataDirOverride() ?: resolveAppDataDir()).also { Files.createDirectories(it) }
    }

    val cacheDir: Path by lazy {
        (dataDirOverride()?.resolve("cache") ?: resolveCacheDir()).also { Files.createDirectories(it) }
    }

    /**
     * Directory that replaces the per-user data and cache directories, read only from the
     * `boatflix.data.dir` system property (the desktop test task sets it; the packaged app never does).
     */
    internal fun dataDirOverride(value: String? = System.getProperty(DATA_DIR_PROPERTY)): Path? =
        value?.takeIf { it.isNotBlank() }?.let { Paths.get(it).toAbsolutePath().normalize() }

    fun store(name: String): Store = synchronized(stores) {
        stores.getOrPut(name) { Store(rootDir.resolve("$name.properties"), throwOnFailedWrite = false) }
    }

    /**
     * Stores that hold only account data. They are deleted whole on explicit sign-out or when a
     * different account signs in. Anything not listed here (downloads and their records, logs,
     * TorrServer, updates, window/renderer/updater/server settings, ...) is never touched.
     */
    internal val accountStoreNames: List<String> = listOf(
        "nuvio_auth",
        "nuvio_profiles",
        "nuvio_avatars",
        "nuvio_profile_pin_cache",
        "nuvio_member_access",
        "nuvio_addons",
        "nuvio_plugins",
        "nuvio_library",
        "nuvio_library_display_settings",
        "nuvio_home_catalog_settings",
        "nuvio_meta_screen_settings",
        "nuvio_collections",
        "nuvio_collection_mobile_settings",
        "nuvio_watched",
        "nuvio_watch_progress",
        "nuvio_continue_watching_preferences",
        "nuvio_continue_watching_enrichment",
        "nuvio_episode_release_notifications",
        "nuvio_discover_selection",
        "nuvio_search_history",
        "nuvio_poster_card_style",
        "nuvio_card_depth_style",
        "nuvio_custom_poster_url",
        "nuvio_stream_badge_settings",
        "nuvio_stream_link_cache",
        "nuvio_binge_group_cache",
        "nuvio_player_track_preferences",
        "nuvio_season_view_mode",
        "nuvio_tmdb_settings",
        "nuvio_debrid_settings",
        "nuvio_mdblist_settings",
        "nuvio_mdblist_auth",
        "nuvio_mdblist_sync",
        "nuvio_trakt_auth",
        "nuvio_trakt_library",
        "nuvio_trakt_settings",
        "nuvio_trakt_comments",
        "nuvio_simkl_auth",
        "nuvio_simkl_sync",
    )

    /**
     * Stores that mix per-profile account settings with device-level keys (app language, playback
     * brightness, pending external playback). Only profile-scoped keys are removed from them.
     */
    internal val profileScopedKeyStoreNames: List<String> = listOf(
        "nuvio_theme_settings",
        "nuvio_player_settings",
        "torrent_settings",
    )

    fun wipeAccountData(storeFor: (String) -> Store = ::store) {
        val failures = mutableListOf<Throwable>()
        accountStoreNames.forEach { name ->
            runCatching { storeFor(name).deleteFile() }.onFailure { failures += it }
        }
        profileScopedKeyStoreNames.forEach { name ->
            runCatching { storeFor(name).removeKeysMatching(::isProfileScopedStorageKey) }
                .onFailure { failures += it }
        }
        failures.firstOrNull()?.let { throw it }
    }

    /**
     * Removes the keys of one profile. Downloads are left alone: their files share one directory and
     * stay after the profile.
     */
    fun removeProfileData(profileId: Int, storeFor: (String) -> Store = ::store) {
        val failures = mutableListOf<Throwable>()
        (accountStoreNames + profileScopedKeyStoreNames).forEach { name ->
            runCatching {
                storeFor(name).removeKeysMatching { key -> isStorageKeyOfProfile(key, profileId) }
            }.onFailure { failures += it }
        }
        if (profileId == 1) {
            // Old unscoped sign-in that TraktAuthStorage would otherwise move into a new profile 1.
            runCatching { storeFor("nuvio_trakt_auth").remove("trakt_auth") }.onFailure { failures += it }
        }
        failures.firstOrNull()?.let { throw it }
    }

    private fun resolveAppDataDir(): Path {
        val osName = System.getProperty("os.name").orEmpty().lowercase(Locale.ROOT)
        val userHome = Paths.get(System.getProperty("user.home").orEmpty())
        return when {
            osName.contains("mac") -> userHome.resolve("Library/Application Support/BOATFLIX")
            osName.contains("win") -> {
                val appData = System.getenv("APPDATA")?.takeIf { it.isNotBlank() }
                (appData?.let(Paths::get) ?: userHome.resolve("AppData/Roaming")).resolve("BOATFLIX")
            }
            else -> {
                val xdgConfig = System.getenv("XDG_CONFIG_HOME")?.takeIf { it.isNotBlank() }
                (xdgConfig?.let(Paths::get) ?: userHome.resolve(".config")).resolve("boatflix")
            }
        }
    }

    private fun resolveCacheDir(): Path {
        val osName = System.getProperty("os.name").orEmpty().lowercase(Locale.ROOT)
        val userHome = Paths.get(System.getProperty("user.home").orEmpty())
        return when {
            osName.contains("mac") -> userHome.resolve("Library/Caches/BOATFLIX")
            osName.contains("win") -> {
                val localAppData = System.getenv("LOCALAPPDATA")?.takeIf { it.isNotBlank() }
                (localAppData?.let(Paths::get) ?: userHome.resolve("AppData/Local")).resolve("BOATFLIX/Cache")
            }
            else -> {
                val xdgCache = System.getenv("XDG_CACHE_HOME")?.takeIf { it.isNotBlank() }
                (xdgCache?.let(Paths::get) ?: userHome.resolve(".cache")).resolve("boatflix")
            }
        }
    }

    /**
     * With [throwOnFailedWrite] off, a write that fails (disk full, file locked) keeps the value in memory
     * and goes to disk with the next write. Thrown on the UI thread, the error would close the window, in
     * the middle of a film too. [putStringOrThrow] is for callers that act on the failure.
     */
    internal class Store(
        private val file: Path,
        private val throwOnFailedWrite: Boolean = true,
        private val readFile: (source: Path, target: Properties) -> Unit = ::readProperties,
        private val retryBudget: ReadRetryBudget = readRetryBudget,
        private val replaceFile: (source: Path, target: Path) -> Unit = ::moveAtomically,
    ) {
        private val lock = Any()
        private val properties = Properties()
        private var loaded = false
        private var staleTempFilesChecked = false

        /** A write failed, so the file is older than [properties]. */
        private var unsaved = false

        /** Keys the app was told are empty while the file could not be read. */
        private val missedKeys = mutableSetOf<String>()

        /** New values of keys whose stored value the app has never seen, kept for this run only. */
        private val sessionValues = mutableMapOf<String, String?>()

        fun contains(key: String): Boolean = getString(key) != null

        fun getString(key: String): String? = synchronized(lock) {
            ensureLoaded()
            if (key in sessionValues) return@synchronized sessionValues[key]
            if (!loaded) {
                missedKeys += key
                return@synchronized null
            }
            missedKeys -= key
            properties.getProperty(key)
        }

        fun putString(key: String, value: String?) = put(key, value, throwOnFailedWrite)

        fun putStringOrThrow(key: String, value: String?) = put(key, value, throwOnFailure = true)

        private fun put(key: String, value: String?, throwOnFailure: Boolean) = synchronized(lock) {
            ensureLoaded()
            if (!loaded || (key in missedKeys && properties.containsKey(key))) {
                // The caller started from "empty" because the file could not be read. Saving its value
                // would replace, for example, a whole watch history with the few rows of this run.
                missedKeys += key
                sessionValues[key] = value
                return@synchronized
            }
            sessionValues -= key
            val changed = if (value == null) {
                properties.remove(key) != null
            } else {
                properties.setProperty(key, value) != value
            }
            if (changed || unsaved) persist(throwOnFailure)
        }

        fun getBoolean(key: String): Boolean? =
            getString(key)?.toBooleanStrictOrNull()

        fun putBoolean(key: String, value: Boolean) {
            putString(key, value.toString())
        }

        fun getInt(key: String): Int? =
            getString(key)?.toIntOrNull()

        fun putInt(key: String, value: Int) {
            putString(key, value.toString())
        }

        fun getFloat(key: String): Float? =
            getString(key)?.toFloatOrNull()

        fun putFloat(key: String, value: Float) {
            putString(key, value.toString())
        }

        fun getStringSet(key: String): Set<String>? =
            getString(key)?.let { payload ->
                runCatching { json.decodeFromString<List<String>>(payload).toSet() }.getOrNull()
            }

        fun putStringSet(key: String, values: Set<String>) {
            putString(key, json.encodeToString(values.toList()))
        }

        fun remove(key: String) = removeAll(listOf(key))

        fun removeAll(keys: Iterable<String>) = synchronized(lock) {
            ensureLoaded()
            var changed = unsaved
            keys.forEach { key ->
                missedKeys -= key
                sessionValues -= key
                if (properties.remove(key) != null) changed = true
            }
            if (changed) persist()
        }

        fun clearInMemory() = synchronized(lock) {
            forget()
        }

        fun deleteFile() = synchronized(lock) {
            forget()
            Files.deleteIfExists(file)
            Files.deleteIfExists(damagedCopy)
        }

        fun removeKeysMatching(predicate: (String) -> Boolean) = synchronized(lock) {
            ensureLoaded()
            missedKeys.removeAll(predicate)
            sessionValues.keys.removeAll(predicate)
            val keys = properties.stringPropertyNames().filter(predicate)
            keys.forEach { key -> properties.remove(key) }
            if (keys.isNotEmpty()) persist()
        }

        private fun forget() {
            properties.clear()
            missedKeys.clear()
            sessionValues.clear()
            unsaved = false
            loaded = false
        }

        private val damagedCopy: Path
            get() = file.resolveSibling("${file.fileName}$DAMAGED_FILE_SUFFIX")

        private fun ensureLoaded() {
            if (loaded) return
            if (!staleTempFilesChecked) {
                staleTempFilesChecked = true
                runCatching { deleteStaleTempFiles(file) }
            }
            var attempt = 1
            while (true) {
                properties.clear()
                if (!file.exists()) {
                    loaded = true
                    return
                }
                try {
                    readFile(file, properties)
                    loaded = true
                    return
                } catch (error: IOException) {
                    // Could not read the file (e.g. locked by another process). Stay unloaded so that
                    // the next access retries and persist() never overwrites it with partial data.
                    properties.clear()
                    if (!retryBudget.waitBeforeRetry(attempt)) {
                        if (missedKeys.isEmpty()) log.w(error) { "Could not read ${file.fileName}; its data is kept as it is" }
                        return
                    }
                    attempt++
                } catch (error: IllegalArgumentException) {
                    // Malformed content: keep what could be parsed, as before, and the file itself next to it.
                    runCatching { if (!damagedCopy.exists()) Files.copy(file, damagedCopy) }
                    log.w(error) { "${file.fileName} is damaged" }
                    loaded = true
                    return
                }
            }
        }

        private fun persist(throwOnFailure: Boolean = throwOnFailedWrite) {
            if (!loaded) return
            try {
                writeFile()
                unsaved = false
            } catch (error: IOException) {
                if (!unsaved) log.w(error) { "Could not save ${file.fileName}" }
                unsaved = true
                if (throwOnFailure) throw error
            }
        }

        private fun writeFile() {
            val directory = file.parent
            Files.createDirectories(directory)
            val temp = Files.createTempFile(directory, "${file.fileName}.", TEMP_FILE_SUFFIX)
            try {
                FileChannel.open(temp, StandardOpenOption.WRITE).use { channel ->
                    val output = Channels.newOutputStream(channel)
                    properties.store(output, "BOATFLIX desktop preferences")
                    output.flush()
                    channel.force(true)
                }
                replaceFile(temp, file)
            } catch (error: Throwable) {
                runCatching { Files.deleteIfExists(temp) }
                throw error
            }
        }
    }

    internal const val DATA_DIR_PROPERTY = "boatflix.data.dir"
    private const val TEMP_FILE_SUFFIX = ".tmp"
    private const val DAMAGED_FILE_SUFFIX = ".damaged"
    private const val MOVE_ATTEMPTS = 5
    private val staleTempFileAge: Duration = Duration.ofMinutes(1)

    private fun readProperties(source: Path, target: Properties) {
        Files.newInputStream(source).use { input -> target.load(input) }
    }

    /**
     * Waiting time for files another program holds open for a moment (antivirus, backup). All stores
     * share it, so that they delay the start of the app by one second at most, together.
     */
    internal class ReadRetryBudget(
        private var remainingMs: Long = 1_000L,
        private val sleep: (Long) -> Unit = Thread::sleep,
    ) {
        @Synchronized
        fun waitBeforeRetry(attempt: Int): Boolean {
            val delayMs = minOf(20L * attempt, remainingMs)
            if (delayMs <= 0L) return false
            remainingMs -= delayMs
            sleep(delayMs)
            return true
        }
    }

    /** Replaces [target] with [source] in one step, so readers see either the old or the new file. */
    internal fun moveAtomically(source: Path, target: Path) {
        var attempt = 1
        while (true) {
            try {
                try {
                    Files.move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                } catch (unsupported: AtomicMoveNotSupportedException) {
                    Files.move(source, target, StandardCopyOption.REPLACE_EXISTING)
                }
                return
            } catch (error: FileSystemException) {
                // Windows: the target can be briefly held open by another process or writer
                // (indexer, antivirus, a concurrent replace), which fails with access denied or a sharing violation.
                if (attempt >= MOVE_ATTEMPTS) throw error
                Thread.sleep(20L * attempt)
                attempt++
            }
        }
    }

    /** Removes temp files left behind by a write that was interrupted before its move. */
    internal fun deleteStaleTempFiles(file: Path, now: Instant = Instant.now()) {
        val directory = file.parent ?: return
        if (!Files.isDirectory(directory)) return
        val cutoff = now.minus(staleTempFileAge)
        Files.newDirectoryStream(directory, "${file.fileName}.*$TEMP_FILE_SUFFIX").use { entries ->
            entries.forEach { entry ->
                runCatching {
                    if (Files.getLastModifiedTime(entry).toInstant().isBefore(cutoff)) {
                        Files.deleteIfExists(entry)
                    }
                }
            }
        }
    }
}
