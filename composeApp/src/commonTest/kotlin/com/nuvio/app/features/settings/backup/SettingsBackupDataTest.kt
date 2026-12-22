package com.nuvio.app.features.settings.backup

import com.nuvio.app.features.collection.newBackupCollections
import com.nuvio.app.features.library.LibraryItem
import com.nuvio.app.features.library.libraryBackupChanges
import com.nuvio.app.features.library.libraryItemKey
import com.nuvio.app.features.watched.WatchedItem
import com.nuvio.app.features.watched.watchedBackupChanges
import com.nuvio.app.features.watched.watchedItemKey
import com.nuvio.app.features.watchprogress.WatchProgressEntry
import com.nuvio.app.features.watchprogress.newestByProgressKey
import com.nuvio.app.features.watchprogress.watchProgressBackupChanges
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

class SettingsBackupDataTest {

    private val publicAddon = "https://raw.githubusercontent.com/wGodfather/BOAT/main/manifest.json"
    private val poster = "https://image.tmdb.org/t/p/w500/8cdWjvZQUExUUTzyp4t6EDMubfO.jpg"

    private fun libraryItem(id: String = "tt0137523", savedAt: Long = 1_000L, name: String = "Film") =
        LibraryItem(id = id, type = "movie", name = name, poster = poster, savedAtEpochMs = savedAt)

    private fun watchedItem(type: String = "series", episode: Int = 1, markedAt: Long = 1_000L) =
        WatchedItem(
            id = "tt0903747",
            type = type,
            name = "Dizi",
            season = 1,
            episode = episode,
            markedAtEpochMs = markedAt,
        )

    private fun progressEntry(
        updatedAt: Long = 1_000L,
        positionMs: Long = 600_000L,
        progressKey: String? = null,
    ) = WatchProgressEntry(
        contentType = "series",
        parentMetaId = "tt0903747",
        parentMetaType = "series",
        videoId = "tt0903747:1:2",
        title = "Dizi",
        poster = poster,
        seasonNumber = 1,
        episodeNumber = 2,
        lastPositionMs = positionMs,
        durationMs = 2_400_000L,
        lastUpdatedEpochMs = updatedAt,
        progressKey = progressKey,
    )

    private val collections = Json.parseToJsonElement(
        """[{"id":"c1","title":"Favoriler","backdropImageUrl":"$poster","future_key":7,"folders":[
            {"id":"f1","title":"Klasör","sources":[
                {"provider":"addon","addonId":"boat","type":"movie","catalogId":"popular"}]}]}]""",
    ) as JsonArray

    private fun file(data: SettingsBackupData): String = encodeSettingsBackup(
        rawSettings = JsonObject(emptyMap()),
        appVersion = "1.49.0",
        createdAt = "2026-12-22T10:00:00Z",
        data = data,
    )

    private fun decodedData(text: String): SettingsBackupData? =
        assertIs<SettingsBackupDecodeResult.Success>(decodeSettingsBackup(text)).envelope.data

    private fun rawFile(dataJson: String, version: Int = SETTINGS_BACKUP_FORMAT_VERSION): String =
        """{"format":"$SETTINGS_BACKUP_FORMAT","format_version":$version,"settings":{},"data":$dataJson}"""

    // Round trip

    @Test
    fun everyPartSurvivesTheRoundTrip() {
        val data = SettingsBackupData(
            library = listOf(libraryItem()),
            watched = listOf(watchedItem()),
            watchProgress = listOf(progressEntry()),
            collections = collections,
            addons = listOf(SettingsBackupAddon(url = publicAddon, name = "BOAT", enabled = false)),
            pluginRepositories = listOf(publicAddon),
        )

        val decoded = assertNotNull(decodedData(file(data)))

        assertEquals(data, decoded)
        assertEquals(
            SettingsBackupSummary(
                library = 1, watched = 1, watchProgress = 1, collections = 1, addons = 1, pluginRepositories = 1,
            ),
            decoded.summary(),
        )
    }

    @Test
    fun streamAddressesAndDeviceOnlyEntriesAreNotExported() {
        val secret = "SECRETVALUE"
        val text = file(
            SettingsBackupData(
                library = listOf(
                    libraryItem().copy(
                        poster = "https://api.ratingposterdb.com/$secret/imdb/poster-default/tt0137523.jpg",
                        rawPosterUrl = poster,
                        listKeys = setOf("trakt:$secret"),
                    ),
                    libraryItem(id = "file:///storage/$secret.mkv"),
                ),
                watchProgress = listOf(
                    progressEntry().copy(
                        lastSourceUrl = "https://cdn.example/$secret/video.mkv",
                        providerAddonId = "addon:torrentio:https://torrentio.example/realdebrid=$secret/manifest.json",
                        lastStreamTitle = secret,
                        progressKey = "server-$secret",
                    ),
                    progressEntry().copy(videoId = "/storage/emulated/0/$secret.mkv", parentMetaId = "local"),
                ),
            ),
        )

        assertFalse(secret in text)
        val decoded = assertNotNull(decodedData(text))
        assertEquals(listOf(poster), decoded.library.map { it.poster })
        assertEquals(listOf("tt0903747:1:2"), decoded.watchProgress.map { it.videoId })
    }

    // Addresses

    @Test
    fun addonAddressesThatMayHoldAKeyAreLeftOutAndCounted() {
        val data = SettingsBackupData(
            addons = listOf(
                SettingsBackupAddon(publicAddon),
                SettingsBackupAddon("https://v3-cinemeta.strem.io/manifest.json"),
                SettingsBackupAddon("https://torrentio.example/providers=yts|realdebrid=SECRET/manifest.json"),
                SettingsBackupAddon("https://comet.example/eyJkZWJyaWQiOiJTRUNSRVQifQ/manifest.json"),
                SettingsBackupAddon("https://addon.example/manifest.json?token=SECRET"),
                SettingsBackupAddon("https://user:SECRET@addon.example/manifest.json"),
                SettingsBackupAddon("https://addon.example/SECRET/manifest.json"),
            ),
            pluginRepositories = listOf(publicAddon, "https://plugins.example/SECRET/manifest.json"),
        )
        val text = file(data)

        assertFalse("SECRET" in text)
        assertFalse("eyJ" in text)
        val decoded = assertNotNull(decodedData(text))
        assertEquals(
            listOf(publicAddon, "https://v3-cinemeta.strem.io/manifest.json"),
            decoded.addons.map { it.url },
        )
        assertEquals(listOf(publicAddon), decoded.pluginRepositories)
        assertEquals(6, decoded.leftOutAddresses)
    }

    @Test
    fun addonAddressesInAFileAreCheckedAgainOnImport() {
        val decoded = assertNotNull(
            decodedData(rawFile("""{"addons":[{"url":"file:///etc/manifest.json"},{"url":"$publicAddon"}]}""")),
        )
        assertEquals(listOf(publicAddon), decoded.addons.map { it.url })
    }

    @Test
    fun publicImageLinksAreKeptAndLinksWithAKeyAreNot() {
        listOf(
            poster,
            "https://images.metahub.space/poster/small/tt0137523/img",
            "https://media.kitsu.app/anime/poster_images/7442/small.jpg?1597604210",
            "https://m.media-amazon.com/images/M/MV5BMTAw@._V1_SX300.jpg",
            "https://wsrv.nl/?url=https://image.tmdb.org/t/p/w500/qJ2tW6WMUDux911r6m7haRef0WH.jpg",
            "https://wsrv.nl/?url=https://simkl.in/posters/12/1234567890abcdef_m.webp&q=90",
            "https://simkl.com/tv/11121/breaking-bad",
            "https://addon.example/images/poster/tt0137523.jpg",
        ).forEach { assertTrue(isShareableLink(it), it) }
        listOf(
            "https://api.ratingposterdb.com/t0-free/imdb/poster-default/tt0137523.jpg",
            "https://posters.example/tt0137523.jpg?api_key=abc",
            "https://posters.example/tt0137523.jpg?token=abc",
            "https://posters.example/550e8400-e29b-41d4-a716-446655440000/tt0137523.jpg",
            "file:///storage/poster.jpg",
            // Short keys that look like a word are only recognised by their place.
            "https://posters.example/secretkey/tt0137523.jpg",
            "https://posters.example/poster/secretkey",
            "https://posters.example/tt0137523.jpg?u=secretkey",
            "https://wsrv.nl/?url=https://posters.example/secretkey/tt0137523.jpg",
            "https://wsrv.nl/?url=$poster&default=https://posters.example/secretkey/tt0137523.jpg",
            "https://wsrv.nl/?url=$poster&default=https://api.ratingposterdb.com/t0-free/imdb/poster-default/tt0137523.jpg",
            "https://wsrv.nl/?url=$poster&url=https://posters.example/secretkey/tt0137523.jpg",
            "https://wsrv.nl/secretkey?url=$poster",
            "https://posters.example/tt0137523.jpg#token=abc",
            "$poster#secretkey",
            "https://image.tmdb.org.example/secretkey/tt0137523.jpg",
        ).forEach { assertFalse(isShareableLink(it), it) }
        listOf("https://mine.example/a.jpg", "https://wsrv.nl/?url=https://mine.example/a.jpg").forEach {
            assertFalse(isShareableLink(it, privateHosts = setOf("mine.example")), it)
        }
    }

    // Old, newer and damaged files

    @Test
    fun settingsOnlyFileOfTheOldFormatStillLoads() {
        val text = """{"format":"$SETTINGS_BACKUP_FORMAT","format_version":1,"settings":{
            "notifications_settings":{"episode_release_alerts_enabled":true}}}"""

        val envelope = assertIs<SettingsBackupDecodeResult.Success>(decodeSettingsBackup(text)).envelope

        assertEquals(1, envelope.formatVersion)
        assertNull(envelope.data)
        assertTrue("notifications_settings" in envelope.settings)
    }

    @Test
    fun theNewFormatHasAVersionOldAppsRefuse() {
        val root = Json.parseToJsonElement(file(SettingsBackupData())).jsonObject
        assertEquals("2", root["format_version"].toString())
    }

    @Test
    fun oneDamagedEntryRejectsTheWholeFile() {
        listOf(
            """[]""",
            """"text"""",
            """{"library":{}}""",
            """{"library":[{"id":"tt1","type":"movie","name":"A"}]}""",
            """{"library":[{"id":" ","type":"movie","name":"A","savedAtEpochMs":1}]}""",
            """{"library":[{"id":"tt1","type":"movie","name":"A","savedAtEpochMs":"soon"}]}""",
            """{"watched":[{"id":"tt1","type":"movie","name":"A","markedAtEpochMs":-1}]}""",
            """{"watch_progress":[{"videoId":"tt1"}]}""",
            """{"collections":[{"id":"c1"}]}""",
            """{"collections":[{"id":"","title":"A"}]}""",
            """{"addons":["$publicAddon"]}""",
            """{"plugin_repositories":[{"url":"$publicAddon"}]}""",
            """{"left_out_addresses":-1}""",
        ).forEach { data ->
            assertEquals(SettingsBackupDecodeResult.Unreadable, decodeSettingsBackup(rawFile(data)), data)
        }
        val text = file(SettingsBackupData(library = listOf(libraryItem())))
        assertEquals(SettingsBackupDecodeResult.Unreadable, decodeSettingsBackup(text.dropLast(20)))
    }

    @Test
    fun tooManyEntriesAreRefusedOnImportAndCutToTheNewestOnExport() {
        val items = List(SETTINGS_BACKUP_MAX_ITEMS + 1) { index -> libraryItem(id = "tt$index", savedAt = index.toLong()) }

        val exported = sanitizeDataForBackup(SettingsBackupData(library = items)).library

        assertEquals(SETTINGS_BACKUP_MAX_ITEMS, exported.size)
        assertEquals("tt$SETTINGS_BACKUP_MAX_ITEMS", exported.first().id)
        val tooMany = List(SETTINGS_BACKUP_MAX_ITEMS + 1) { """{"id":"a","type":"b","name":"","savedAtEpochMs":1}""" }
        assertEquals(
            SettingsBackupDecodeResult.Unreadable,
            decodeSettingsBackup(rawFile("""{"library":[${tooMany.joinToString(",")}]}""")),
        )
    }

    // Merge

    @Test
    fun libraryKeepsTheNewerItemAndIsUnchangedTheSecondTime() {
        val local = listOf(libraryItem(id = "a", savedAt = 50L, name = "yerel"), libraryItem(id = "b", savedAt = 10L))
            .associateBy { libraryItemKey(it.id, it.type) }
        val imported = listOf(
            libraryItem(id = "a", savedAt = 40L, name = "yedek"),
            libraryItem(id = "b", savedAt = 20L, name = "yedek").copy(poster = null),
            libraryItem(id = "c", savedAt = 5L),
            libraryItem(id = "c", savedAt = 6L),
        )

        val changes = libraryBackupChanges(local, imported)
        val merged = local + changes

        assertEquals(setOf("movie:b", "movie:c"), changes.keys)
        assertEquals("yerel", merged.getValue("movie:a").name)
        assertEquals("yedek", merged.getValue("movie:b").name)
        assertEquals(poster, merged.getValue("movie:b").poster, "a link the backup left out is kept")
        assertEquals(6L, merged.getValue("movie:c").savedAtEpochMs)
        assertTrue(libraryBackupChanges(merged, imported).isEmpty())
    }

    @Test
    fun watchedMarksAreNotDoubledUnderATypeAlias() {
        val local = listOf(watchedItem(type = "series", episode = 1, markedAt = 100L), watchedItem(episode = 2, markedAt = 100L))
            .associateBy { watchedItemKey(it.type, it.id, it.season, it.episode) }
        val imported = listOf(
            watchedItem(type = "tv", episode = 1, markedAt = 200L),
            watchedItem(type = "tv", episode = 2, markedAt = 90L),
            watchedItem(type = "tv", episode = 3, markedAt = 90L),
        )

        val changes = watchedBackupChanges(local, imported)
        val merged = local + changes

        assertEquals(3, merged.size)
        assertEquals(200L, merged.getValue("series:tt0903747:1:1").markedAtEpochMs)
        assertEquals("series", merged.getValue("series:tt0903747:1:1").type)
        assertEquals(100L, merged.getValue("series:tt0903747:1:2").markedAtEpochMs)
        assertTrue(watchedBackupChanges(merged, imported).isEmpty())
    }

    @Test
    fun progressKeepsTheLaterPositionAndTheLocalKey() {
        val local = listOf(progressEntry(updatedAt = 100L, positionMs = 60_000L, progressKey = "opaque"))

        assertTrue(watchProgressBackupChanges(local, listOf(progressEntry(updatedAt = 100L))).isEmpty())
        assertTrue(watchProgressBackupChanges(local, listOf(progressEntry(updatedAt = 99L))).isEmpty())

        val newer = listOf(progressEntry(updatedAt = 101L).copy(poster = null))
        val changes = watchProgressBackupChanges(local, newer)

        assertEquals(1, changes.size)
        assertEquals("opaque", changes.single().progressKey)
        assertEquals(600_000L, changes.single().lastPositionMs)
        assertEquals(poster, changes.single().poster)
        val merged = (local + changes).newestByProgressKey().values
        assertEquals(1, merged.size)
        assertTrue(watchProgressBackupChanges(merged, newer).isEmpty())
    }

    @Test
    fun progressOfAnotherTitleIsAdded() {
        val other = progressEntry().copy(parentMetaId = "tt1", videoId = "tt1:1:2")
        val changes = watchProgressBackupChanges(listOf(progressEntry()), listOf(other))
        assertEquals(listOf("tt1_s1e2"), changes.map { it.progressKey })
    }

    @Test
    fun existingCollectionsAreKeptAndNewOnesAddedOnce() {
        val added = newBackupCollections(existing = emptyList(), imported = JsonArray(List(2) { collections[0] }))
        assertEquals(listOf("c1"), added.values.map { it.id })
        val local = added.values.map { it.copy(title = "Yerel") }
        assertTrue(newBackupCollections(existing = local, imported = collections).isEmpty())
    }
}
