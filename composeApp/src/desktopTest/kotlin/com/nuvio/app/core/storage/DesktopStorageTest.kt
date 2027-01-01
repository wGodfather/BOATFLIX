package com.nuvio.app.core.storage

import java.io.IOException
import java.nio.file.Files
import java.nio.file.attribute.FileTime
import java.nio.file.Path
import java.util.Collections
import java.util.Properties
import kotlin.streams.toList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DesktopStorageTest {
    @Test
    fun boatflix_preferences_do_not_modify_a_nuvio_store() {
        if (System.getenv("BOATFLIX_STORAGE_ISOLATION_TEST") != "true") return
        val temporaryRoot = Path.of(checkNotNull(System.getenv("RUNNER_TEMP"))).toAbsolutePath().normalize()
        val appData = Path.of(checkNotNull(System.getenv("APPDATA"))).toAbsolutePath().normalize()
        check(appData.startsWith(temporaryRoot)) { "This test requires disposable application data" }
        assertEquals(appData.resolve("BOATFLIX"), DesktopStorage.rootDir)
        assertNotEquals(appData.resolve("Nuvio"), DesktopStorage.rootDir)

        val legacyDirectory = appData.resolve("Nuvio")
        Files.createDirectories(legacyDirectory)
        val legacyFile = legacyDirectory.resolve("independence_fixture.properties")
        val original = "profile=original-nuvio-profile\n"
        Files.writeString(legacyFile, original)
        val store = DesktopStorage.store("independence_fixture")
        try {
            store.putString("profile", "boatflix-profile")
            assertEquals("boatflix-profile", store.getString("profile"))
            assertEquals(original, Files.readString(legacyFile))
        } finally {
            store.remove("profile")
            Files.deleteIfExists(DesktopStorage.rootDir.resolve("independence_fixture.properties"))
            Files.deleteIfExists(legacyFile)
        }
    }

    @Test
    fun data_dir_override_is_used_only_when_the_property_has_a_value() {
        assertNull(DesktopStorage.dataDirOverride(null))
        assertNull(DesktopStorage.dataDirOverride("  "))
        val directory = Files.createTempDirectory("desktop-storage-override")
        try {
            assertEquals(directory.toAbsolutePath().normalize(), DesktopStorage.dataDirOverride(directory.resolve("x/..").toString()))
        } finally {
            Files.deleteIfExists(directory)
        }
    }

    @Test
    fun test_runs_with_the_override_never_use_the_per_user_directory() {
        val configured = System.getProperty(DesktopStorage.DATA_DIR_PROPERTY) ?: return
        val expected = checkNotNull(DesktopStorage.dataDirOverride(configured))
        assertEquals(expected, DesktopStorage.rootDir)
        assertEquals(expected.resolve("cache"), DesktopStorage.cacheDir)
        assertTrue(Files.isDirectory(DesktopStorage.rootDir))
    }

    @Test
    fun unchanged_operations_do_not_rewrite_the_store() {
        val directory = Files.createTempDirectory("desktop-storage-test")
        val file = directory.resolve("preferences.properties")
        try {
            val store = DesktopStorage.Store(file)
            store.putString("key", "value")
            val sentinel = FileTime.fromMillis(1_000L)
            Files.setLastModifiedTime(file, sentinel)

            store.putString("key", "value")
            store.remove("missing")
            store.removeAll(listOf("also-missing"))

            assertEquals(sentinel, Files.getLastModifiedTime(file))

            store.putString("key", "updated")

            assertNotEquals(sentinel, Files.getLastModifiedTime(file))
        } finally {
            Files.deleteIfExists(file)
            Files.deleteIfExists(directory)
        }
    }

    @Test
    fun account_wipe_keeps_downloads_logs_torrserver_and_device_settings() {
        val root = Files.createTempDirectory("desktop-storage-wipe")
        try {
            val stores = mutableMapOf<String, DesktopStorage.Store>()
            val storeFor = { name: String ->
                stores.getOrPut(name) { DesktopStorage.Store(root.resolve("$name.properties")) }
            }
            storeFor("nuvio_library").putString("library_payload_1", "[movie]")
            storeFor("nuvio_watch_progress").putString("watch_progress_payload_1", "[progress]")
            storeFor("nuvio_auth").putString("anonymous_user_id", "anonymous")
            storeFor("nuvio_downloads").putString("downloads_payload_1", "[download]")
            storeFor("nuvio_window_state").putString("maximized", "true")
            storeFor("nuvio_player_runtime").putString("volume", "80")
            storeFor("nuvio_theme_settings").putString("selected_app_language", "tr")
            storeFor("nuvio_theme_settings").putString("selected_theme_1", "DARK")
            storeFor("nuvio_player_settings").putString("pending_external_playback", "pending")
            storeFor("nuvio_player_settings").putString("subtitle_bold_2", "true")
            storeFor("torrent_settings").putString("p2p_enabled_1", "true")
            val keptFiles = listOf(
                "downloads/Movie (2024)/movie.mkv",
                "downloads/episode.mkv.part",
                "logs/desktop.log",
                "torrserver/bin/windows/TorrServer.exe",
                "torrserver/config.db",
                "updates/BOATFLIX-setup.msi",
            ).map { relative -> root.resolve(relative) }
            keptFiles.forEach { path ->
                Files.createDirectories(path.parent)
                Files.writeString(path, "keep")
            }

            DesktopStorage.wipeAccountData(storeFor)

            assertFalse(Files.exists(root.resolve("nuvio_library.properties")))
            assertFalse(Files.exists(root.resolve("nuvio_watch_progress.properties")))
            assertFalse(Files.exists(root.resolve("nuvio_auth.properties")))
            assertNull(storeFor("nuvio_library").getString("library_payload_1"))
            keptFiles.forEach { path -> assertEquals("keep", Files.readString(path)) }

            fun reread(name: String) = DesktopStorage.Store(root.resolve("$name.properties"))
            assertEquals("[download]", reread("nuvio_downloads").getString("downloads_payload_1"))
            assertEquals("true", reread("nuvio_window_state").getString("maximized"))
            assertEquals("80", reread("nuvio_player_runtime").getString("volume"))
            assertEquals("tr", reread("nuvio_theme_settings").getString("selected_app_language"))
            assertNull(reread("nuvio_theme_settings").getString("selected_theme_1"))
            assertEquals("pending", reread("nuvio_player_settings").getString("pending_external_playback"))
            assertNull(reread("nuvio_player_settings").getString("subtitle_bold_2"))
            assertNull(reread("torrent_settings").getString("p2p_enabled_1"))
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun removing_a_profile_deletes_its_keys_in_every_store_and_nothing_else() {
        val root = Files.createTempDirectory("desktop-storage-profile")
        try {
            val stores = mutableMapOf<String, DesktopStorage.Store>()
            val storeFor = { name: String ->
                stores.getOrPut(name) { DesktopStorage.Store(root.resolve("$name.properties")) }
            }
            val perProfileStores = listOf(
                "nuvio_library" to "library",
                "nuvio_watched" to "watched",
                "nuvio_watch_progress" to "watch_progress",
                "nuvio_addons" to "installed_addon_urls",
                "nuvio_addons" to "default_addon_seeded",
                "nuvio_plugins" to "plugins_state",
                "nuvio_profile_pin_cache" to "profile_pin",
                "nuvio_search_history" to "search_history",
                "nuvio_tmdb_settings" to "tmdb_enabled",
                "nuvio_trakt_auth" to "trakt_auth_payload",
                "nuvio_simkl_auth" to "simkl_access_token",
                "nuvio_player_track_preferences" to "subtitle_type|tt1:1:2",
                "nuvio_theme_settings" to "selected_theme",
                "nuvio_player_settings" to "subtitle_bold",
                "torrent_settings" to "p2p_enabled",
            )
            perProfileStores.forEach { (store, key) ->
                listOf(1, 2, 3, 12).forEach { id -> storeFor(store).putString("${key}_$id", "of $id") }
            }
            storeFor("nuvio_plugins").putString("scraper_code_2_ab12", "code")
            val kept = listOf(
                Triple("nuvio_plugins", "scraper_code_3_ab12", "code"),
                Triple("nuvio_plugins", "settings_scraper_2", "shared"),
                Triple("nuvio_downloads", "downloads_2", "[download]"),
                Triple("nuvio_theme_settings", "selected_app_language", "tr"),
                Triple("nuvio_player_settings", "pending_external_playback", "pending"),
                Triple("nuvio_auth", "anonymous_user_id", "anonymous"),
                Triple("nuvio_profiles", "profiles", "[profiles]"),
            )
            kept.forEach { (store, key, value) -> storeFor(store).putString(key, value) }

            DesktopStorage.removeProfileData(2, storeFor)

            fun reread(name: String) = DesktopStorage.Store(root.resolve("$name.properties"))
            perProfileStores.forEach { (store, key) ->
                assertNull(reread(store).getString("${key}_2"), "$store/$key")
                listOf(1, 3, 12).forEach { id -> assertEquals("of $id", reread(store).getString("${key}_$id")) }
            }
            assertNull(reread("nuvio_plugins").getString("scraper_code_2_ab12"))
            kept.forEach { (store, key, value) -> assertEquals(value, reread(store).getString(key), "$store/$key") }
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun device_level_stores_are_never_in_the_account_wipe_lists() {
        val deviceStores = listOf(
            "nuvio_downloads",
            "nuvio_window_state",
            "nuvio_player_runtime",
            "nuvio_desktop_renderer",
            "nuvio_updater",
            "nuvio_sentry_settings",
            "server_configuration",
            "nuvio_sync_client_identity",
            "nuvio_resume_prompt",
            "nuvio_app_icon",
            "nuvio_discord_rich_presence",
        )
        deviceStores.forEach { name ->
            assertFalse(name in DesktopStorage.accountStoreNames, name)
            assertFalse(name in DesktopStorage.profileScopedKeyStoreNames, name)
        }
    }

    @Test
    fun interrupted_write_keeps_the_previous_file_readable() {
        val directory = Files.createTempDirectory("desktop-storage-atomic")
        val file = directory.resolve("preferences.properties")
        try {
            DesktopStorage.Store(file).putString("history", "old")
            val interrupted = DesktopStorage.Store(file) { _, _ -> throw IOException("power lost before the move") }

            assertFailsWith<IOException> { interrupted.putString("history", "new") }

            assertEquals("old", DesktopStorage.Store(file).getString("history"))
            assertEquals(listOf(file), Files.list(directory).use { it.toList() })
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    @Test
    fun a_failed_write_does_not_reach_the_caller_and_is_made_up_for_by_the_next_one() {
        val directory = Files.createTempDirectory("desktop-storage-full-disk")
        val file = directory.resolve("preferences.properties")
        var diskIsFull = true
        try {
            val store = DesktopStorage.Store(file, throwOnFailedWrite = false) { source, target ->
                if (diskIsFull) throw IOException("There is not enough space on the disk")
                DesktopStorage.moveAtomically(source, target)
            }

            store.putString("position", "10")
            assertEquals("10", store.getString("position"))
            assertFalse(Files.exists(file))
            assertFailsWith<IOException> { store.putStringOrThrow("position", "11") }

            diskIsFull = false
            // The same value again: memory has not changed, but the file is behind.
            store.putString("position", "11")
            assertEquals("11", DesktopStorage.Store(file).getString("position"))
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    @Test
    fun a_file_that_is_busy_for_a_moment_is_read_after_a_short_wait() {
        withStoredHistory { file ->
            var busyReads = 3
            val store = storeWithBusyFile(file, isBusy = { busyReads-- > 0 })
            assertEquals("years of history", store.getString("history"))
        }
    }

    @Test
    fun data_that_could_not_be_read_is_never_overwritten() {
        withStoredHistory { file ->
            var isBusy = true
            val store = storeWithBusyFile(file, isBusy = { isBusy })
            assertNull(store.getString("history"))

            // The app starts from nothing and saves that, before and after the file can be read again.
            store.putString("history", "one film")
            isBusy = false
            store.putString("history", "two films")
            store.putString("other", "saved as usual")

            assertEquals("two films", store.getString("history"))
            val nextStart = DesktopStorage.Store(file)
            assertEquals("years of history", nextStart.getString("history"))
            assertEquals("saved as usual", nextStart.getString("other"))
        }
    }

    @Test
    fun waiting_for_busy_files_takes_one_second_for_all_stores_together() {
        withStoredHistory { file ->
            var waitedMs = 0L
            val budget = DesktopStorage.ReadRetryBudget(sleep = { waitedMs += it })
            repeat(5) {
                DesktopStorage.Store(
                    file,
                    readFile = { _, _ -> throw IOException("in use by another process") },
                    retryBudget = budget,
                ).getString("history")
            }
            assertEquals(1_000L, waitedMs)
        }
    }

    @Test
    fun a_damaged_file_is_set_aside_before_it_is_written_again() {
        val directory = Files.createTempDirectory("desktop-storage-damaged")
        val file = directory.resolve("preferences.properties")
        val damaged = "first=kept\nbroken=\\u12\nlast=lost"
        try {
            Files.writeString(file, damaged)
            val store = DesktopStorage.Store(file)
            assertEquals("kept", store.getString("first"))
            store.putString("new", "value")

            val copy = directory.resolve("preferences.properties.damaged")
            assertEquals(damaged, Files.readString(copy))

            store.deleteFile()
            assertFalse(Files.exists(copy))
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    private fun withStoredHistory(block: (Path) -> Unit) {
        val directory = Files.createTempDirectory("desktop-storage-busy")
        try {
            val file = directory.resolve("preferences.properties")
            DesktopStorage.Store(file).putString("history", "years of history")
            block(file)
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    private fun storeWithBusyFile(file: Path, isBusy: () -> Boolean) = DesktopStorage.Store(
        file,
        readFile = { source, target ->
            if (isBusy()) throw IOException("in use by another process")
            Files.newInputStream(source).use { input -> target.load(input) }
        },
        retryBudget = DesktopStorage.ReadRetryBudget(sleep = {}),
    )

    @Test
    fun stale_temp_files_from_a_crashed_write_are_ignored_and_removed() {
        val directory = Files.createTempDirectory("desktop-storage-stale")
        val file = directory.resolve("preferences.properties")
        try {
            DesktopStorage.Store(file).putString("history", "old")
            val stale = directory.resolve("preferences.properties.123.tmp")
            Files.writeString(stale, "history=ha")
            Files.setLastModifiedTime(stale, FileTime.fromMillis(1_000L))
            val inFlight = directory.resolve("preferences.properties.456.tmp")
            Files.writeString(inFlight, "history=in-flight")

            assertEquals("old", DesktopStorage.Store(file).getString("history"))
            assertFalse(Files.exists(stale))
            assertTrue(Files.exists(inFlight))
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    @Test
    fun concurrent_writers_do_not_corrupt_the_file() {
        val directory = Files.createTempDirectory("desktop-storage-concurrent")
        val file = directory.resolve("preferences.properties")
        val failures = Collections.synchronizedList(mutableListOf<Throwable>())
        fun runThreads(count: Int, body: (Int) -> Unit) {
            val threads = (0 until count).map { index ->
                Thread { runCatching { body(index) }.onFailure { failures += it } }
            }
            threads.forEach(Thread::start)
            threads.forEach(Thread::join)
        }
        try {
            val shared = DesktopStorage.Store(file)
            runThreads(8) { writer ->
                repeat(50) { round -> shared.putString("key_$writer", "value_${writer}_$round") }
            }
            val reloaded = DesktopStorage.Store(file)
            (0 until 8).forEach { writer -> assertEquals("value_${writer}_49", reloaded.getString("key_$writer")) }

            // Two independent stores on the same file (e.g. a second app instance).
            val racers = listOf(DesktopStorage.Store(file), DesktopStorage.Store(file))
            runThreads(racers.size) { racer ->
                repeat(50) { round -> racers[racer].putString("racer_$racer", round.toString()) }
            }

            assertTrue(failures.isEmpty(), failures.joinToString { it.toString() })
            val properties = Properties().apply { Files.newInputStream(file).use { load(it) } }
            (0 until 8).forEach { writer ->
                assertEquals("value_${writer}_49", properties.getProperty("key_$writer"))
            }
            assertTrue(properties.getProperty("racer_0") == "49" || properties.getProperty("racer_1") == "49")
            assertEquals(listOf(file), Files.list(directory).use { it.toList() })
        } finally {
            directory.toFile().deleteRecursively()
        }
    }
}
