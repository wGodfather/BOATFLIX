package com.nuvio.app.features.settings.backup

import com.nuvio.app.core.sync.encodeSyncBoolean
import com.nuvio.app.core.sync.encodeSyncInt
import com.nuvio.app.core.sync.encodeSyncString
import com.nuvio.app.features.p2p.P2pSettingsUiState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

class SettingsBackupFormatTest {

    private val credentialKeyPattern =
        Regex("token|secret|password|api_?key|authorization|refresh", RegexOption.IGNORE_CASE)

    /**
     * Every group the export reads, in the `{type,value}` shape the storages export, filled with
     * settings and with every kind of credential found in the app.
     */
    private fun fullyPopulatedRawSettings(): JsonObject = buildJsonObject {
        put(
            "theme_settings",
            buildJsonObject {
                put("selected_theme", encodeSyncString("OCEAN"))
                put("amoled_enabled", encodeSyncBoolean(true))
                put("sync_access_token", encodeSyncString("theme-token"))
            },
        )
        put(
            "poster_card_style_settings_payload",
            """{"widthDp":120,"cornerRadiusDp":8,"nested":{"refreshToken":"r-123","keep":1}}""",
        )
        put("custom_poster_url_pattern", "https://posters.example/PERSONAL-KEY-123/imdb/{imdb_id}.jpg")
        put("custom_poster_enabled_screens", "home,library")
        put("card_depth_style_settings_payload", """{"depth":"flat"}""")
        put(
            "player_settings",
            buildJsonObject {
                put("preferred_audio_language", encodeSyncString("tr"))
                put("subtitle_font_size_sp", encodeSyncInt(22))
                put("animeskip_client_id", encodeSyncString("anime-client"))
                put("introdb_api_key", encodeSyncString("introdb-key"))
                put("someApiKey", encodeSyncString("camel-case-key"))
            },
        )
        put(
            "stream_badge_settings",
            buildJsonObject {
                put("show_quality", encodeSyncBoolean(true))
                put("Authorization", encodeSyncString("Bearer abc"))
            },
        )
        put(
            "debrid_settings",
            buildJsonObject {
                put("debrid_enabled", encodeSyncBoolean(true))
                put("debrid_stream_sort_mode", encodeSyncString("quality"))
                put("debrid_torbox_api_key", encodeSyncString("torbox-key"))
                put("debrid_premiumize_api_key", encodeSyncString("premiumize-key"))
                put("debrid_real_debrid_api_key", encodeSyncString("rd-key"))
                put("debrid_alldebrid_api_key", encodeSyncString("alldebrid-key"))
                put("debrid_pending_device_authorization_torbox", encodeSyncString("device-code"))
            },
        )
        put(
            "tmdb_settings",
            buildJsonObject {
                put("tmdb_enabled", encodeSyncBoolean(true))
                put("tmdb_language", encodeSyncString("tr-TR"))
                put("tmdb_api_key", encodeSyncString("tmdb-key"))
            },
        )
        put(
            "mdblist_settings",
            buildJsonObject {
                put("mdblist_enabled", encodeSyncBoolean(true))
                put("mdblist_api_key", encodeSyncString("mdblist-key"))
                put("mdblist_client_secret", encodeSyncString("mdblist-secret"))
            },
        )
        put("meta_screen_settings_payload", """{"showCast":true,"password":"p"}""")
        put(
            "collection_mobile_settings_payload",
            """[{"id":"c1","session_cookie":"x","access_token":"t"}]""",
        )
        put("continue_watching_settings_payload", """{"daysCap":60}""")
        put("trakt_settings_payload", """{"watchProgressSource":"TRAKT","accessToken":"trakt-access"}""")
        put(
            "trakt_comments_settings",
            buildJsonObject {
                put("trakt_comments_enabled", encodeSyncBoolean(true))
                put("trakt_refresh_token", encodeSyncString("trakt-refresh"))
            },
        )
        put(
            "notifications_settings",
            buildJsonObject { put("episode_release_alerts_enabled", true) },
        )
        put("home_catalog_settings_payload", homeLayout)
        put("p2p_settings", P2pSettingsUiState(p2pEnabled = true, enableUpload = false).toBackupPayload())
        put(
            "account",
            buildJsonObject {
                put("email", "someone@example.com")
                put("password", "hunter2")
            },
        )
        put("watch_history", buildJsonArray { add(JsonPrimitive("tt0137523")) })
    }

    /** Catalog 2 is known by its address here, which holds a personal key. */
    private val homeLayout = """{"heroEnabled":false,"items":[
        {"key":"cinemeta:movie:top","customTitle":"Films","enabled":true,"order":0},
        {"key":"https://addon.example/HOME-KEY-9/manifest.json:movie:top","enabled":false,"order":1},
        {"key":"collection_c1","enabled":false,"order":2}]}"""

    private fun collectKeys(element: JsonElement, into: MutableList<String>) {
        when (element) {
            is JsonObject -> element.forEach { (key, value) ->
                into += key
                collectKeys(value, into)
            }
            is JsonArray -> element.forEach { collectKeys(it, into) }
            is JsonPrimitive -> if (element.isString) {
                // Payload strings that hold JSON are checked as well.
                val nested: JsonElement? = runCatching { Json.parseToJsonElement(element.content) }.getOrNull()
                if (nested != null && (nested is JsonObject || nested is JsonArray)) collectKeys(nested, into)
            }
        }
    }

    private fun exportedFile(): String = encodeSettingsBackup(
        rawSettings = fullyPopulatedRawSettings(),
        appVersion = "1.41.0",
        createdAt = "2026-12-06T10:15:30Z",
    )

    private fun backupFile(settingsJson: String, version: Int = SETTINGS_BACKUP_FORMAT_VERSION): String =
        """{"format":"$SETTINGS_BACKUP_FORMAT","format_version":$version,"settings":$settingsJson}"""

    @Test
    fun exportedBackupContainsNoCredentialLikeKey() {
        val keys = mutableListOf<String>()
        collectKeys(Json.parseToJsonElement(exportedFile()), keys)

        val leaked = keys.filter { credentialKeyPattern.containsMatchIn(it) }
        assertTrue(leaked.isEmpty(), "Credential-like keys in backup: $leaked")
    }

    @Test
    fun exportedBackupContainsNoCredentialValue() {
        val file = exportedFile()
        listOf(
            "theme-token", "r-123", "PERSONAL-KEY-123", "anime-client", "introdb-key", "camel-case-key",
            "Bearer abc", "torbox-key", "premiumize-key", "rd-key", "alldebrid-key", "device-code",
            "tmdb-key", "mdblist-key", "mdblist-secret", "trakt-access", "trakt-refresh", "hunter2",
            "someone@example.com", "tt0137523", "HOME-KEY-9",
        ).forEach { secret ->
            assertFalse(secret in file, "Backup contains $secret")
        }
    }

    @Test
    fun exportedBackupKeepsSettingsAndEnvelope() {
        val root = Json.parseToJsonElement(exportedFile()).jsonObject
        assertEquals(JsonPrimitive(SETTINGS_BACKUP_FORMAT), root["format"])
        assertEquals(JsonPrimitive(SETTINGS_BACKUP_FORMAT_VERSION), root["format_version"])
        assertEquals(JsonPrimitive("1.41.0"), root["app_version"])
        assertEquals(JsonPrimitive("2026-12-06T10:15:30Z"), root["created_at"])

        val settings = root.getValue("settings").jsonObject
        assertEquals(
            SettingsBackupFeatures.map { it.key }.toSet(),
            settings.keys,
            "Every settings group is exported, nothing else",
        )
        assertEquals(
            encodeSyncString("tr"),
            settings.getValue("player_settings").jsonObject["preferred_audio_language"],
        )
        assertEquals(encodeSyncBoolean(true), settings.getValue("debrid_settings").jsonObject["debrid_enabled"])
        assertEquals(JsonPrimitive("home,library"), settings["custom_poster_enabled_screens"])
        assertEquals(JsonPrimitive("""{"depth":"flat"}"""), settings["card_depth_style_settings_payload"])
        assertFalse("custom_poster_url_pattern" in settings)
    }

    @Test
    fun theHomeLayoutKeepsItsCatalogsInTheFile() {
        val settings = Json.parseToJsonElement(exportedFile()).jsonObject.getValue("settings").jsonObject
        val layout = Json.parseToJsonElement(settings.getValue(HOME_LAYOUT_FEATURE_KEY).jsonPrimitive.content).jsonObject
        assertEquals(JsonPrimitive(false), layout["heroEnabled"])
        assertEquals(
            listOf("cinemeta:movie:top", "collection_c1"),
            layout.getValue("items").jsonArray.map { it.jsonObject.getValue("key").jsonPrimitive.content },
        )
    }

    @Test
    fun turningP2pOnIsNeverPartOfABackup() {
        val settings = Json.parseToJsonElement(exportedFile()).jsonObject.getValue("settings").jsonObject
        val p2p = settings.getValue(P2P_FEATURE_KEY).jsonObject
        assertEquals(encodeSyncBoolean(false), p2p["enable_upload"])
        assertTrue(p2p.keys.none { "p2p" in it }, p2p.keys.toString())
    }

    @Test
    fun restoringAHomeLayoutKeepsCatalogsThatOnlyExistHere() {
        val current = """{"heroEnabled":true,"items":[{"key":"a","order":0},{"key":"here","order":1}]}"""
        val backup = """{"heroEnabled":false,"items":[{"key":"b","order":0},{"key":"a","order":1,"customTitle":"A"}]}"""
        val merged = Json.parseToJsonElement(mergeHomeLayouts(current, backup)).jsonObject
        assertEquals(JsonPrimitive(false), merged["heroEnabled"])
        assertEquals(
            listOf("b" to null, "a" to "A", "here" to null),
            merged.getValue("items").jsonArray.map { item ->
                item.jsonObject.getValue("key").jsonPrimitive.content to item.jsonObject["customTitle"]?.jsonPrimitive?.content
            },
        )
        assertEquals(current, mergeHomeLayouts(current, backup = ""), "a file without a layout changes nothing")
    }

    @Test
    fun exportedFileDecodesBack() {
        val decoded = decodeSettingsBackup(exportedFile())
        val success = assertIs<SettingsBackupDecodeResult.Success>(decoded)
        assertEquals("1.41.0", success.envelope.appVersion)
        assertEquals("2026-12-06T10:15:30Z", success.envelope.createdAt)
        assertEquals(SETTINGS_BACKUP_FORMAT_VERSION, success.envelope.formatVersion)
    }

    @Test
    fun otherJsonIsRejectedAsWrongFile() {
        assertEquals(SettingsBackupDecodeResult.WrongFile, decodeSettingsBackup("""{"hello":"world"}"""))
        assertEquals(SettingsBackupDecodeResult.WrongFile, decodeSettingsBackup("""[1,2,3]"""))
        assertEquals(
            SettingsBackupDecodeResult.WrongFile,
            decodeSettingsBackup("""{"format":"other-app","format_version":1,"settings":{}}"""),
        )
    }

    @Test
    fun brokenFilesAreUnreadable() {
        assertEquals(SettingsBackupDecodeResult.Unreadable, decodeSettingsBackup("not json at all"))
        assertEquals(SettingsBackupDecodeResult.Unreadable, decodeSettingsBackup(""))
        val file = exportedFile()
        assertEquals(SettingsBackupDecodeResult.Unreadable, decodeSettingsBackup(file.take(file.length / 2)))
        assertEquals(
            SettingsBackupDecodeResult.Unreadable,
            decodeSettingsBackup("""{"format":"$SETTINGS_BACKUP_FORMAT","format_version":1}"""),
        )
        assertEquals(
            SettingsBackupDecodeResult.Unreadable,
            decodeSettingsBackup("""{"format":"$SETTINGS_BACKUP_FORMAT","settings":{}}"""),
        )
    }

    @Test
    fun knownGroupWithWrongShapeRejectsWholeFile() {
        val file = backupFile(
            """{"player_settings":{"preferred_audio_language":{"type":"string","value":"de"}},
            "theme_settings":"not an object"}""",
        )
        assertEquals(SettingsBackupDecodeResult.Unreadable, decodeSettingsBackup(file))
    }

    @Test
    fun groupEntriesNotInSyncShapeRejectWholeFile() {
        listOf(
            // Plain value instead of {type,value}: the storage replace would wipe the API keys.
            """{"debrid_settings":{"debrid_enabled":true}}""",
            """{"debrid_settings":{"debrid_enabled":{"value":true}}}""",
            """{"debrid_settings":{"debrid_enabled":{"type":"boolean"}}}""",
            """{"debrid_settings":{"debrid_enabled":{"type":{"x":1},"value":true}}}""",
            """{"debrid_settings":{"debrid_enabled":{"type":"unknown","value":true}}}""",
            """{"player_settings":{"preferred_audio_language":{"type":"string","value":{"x":1}}}}""",
            """{"player_settings":{"auto_skip_segment_types":{"type":"string_set","value":"intro"}}}""",
            """{"player_settings":{"auto_skip_segment_types":{"type":"string_set","value":[{"x":1}]}}}""",
            """{"notifications_settings":{"episode_release_alerts_enabled":"yes"}}""",
        ).forEach { settings ->
            assertEquals(SettingsBackupDecodeResult.Unreadable, decodeSettingsBackup(backupFile(settings)), settings)
        }
    }

    @Test
    fun wellFormedSyncEntriesAreAccepted() {
        val file = backupFile(
            """{"player_settings":{
                "preferred_audio_language":{"type":"string","value":"de"},
                "subtitle_font_size_sp":{"type":"int","value":24},
                "hold_to_speed_value":{"type":"float","value":2.0},
                "skip_intro_enabled":{"type":"boolean","value":false},
                "auto_skip_segment_types":{"type":"string_set","value":["intro","outro"]}},
            "notifications_settings":{"episode_release_alerts_enabled":true}}""",
        )
        assertIs<SettingsBackupDecodeResult.Success>(decodeSettingsBackup(file))
    }

    @Test
    fun deeplyNestedFileIsUnreadableWithoutCrashing() {
        val depth = 5_000
        val nested = "[".repeat(depth) + "]".repeat(depth)
        val inGroup = backupFile("""{"theme_settings":{"selected_theme":$nested}}""")
        assertEquals(SettingsBackupDecodeResult.Unreadable, decodeSettingsBackup(inGroup))

        val inUnknownKey = backupFile("""{"future_group":$nested}""")
        assertEquals(SettingsBackupDecodeResult.Unreadable, decodeSettingsBackup(inUnknownKey))

        val inStringPayload = backupFile(
            """{"meta_screen_settings_payload":"${"[".repeat(depth)}${"]".repeat(depth)}"}""",
        )
        assertEquals(SettingsBackupDecodeResult.Unreadable, decodeSettingsBackup(inStringPayload))
    }

    @Test
    fun depthCapAllowsNormalNesting() {
        val nested = "[".repeat(SETTINGS_BACKUP_MAX_JSON_DEPTH) + "]".repeat(SETTINGS_BACKUP_MAX_JSON_DEPTH)
        assertFalse(Json.parseToJsonElement(nested).exceedsJsonDepth())
        val deeper = "[$nested]"
        assertTrue(Json.parseToJsonElement(deeper).exceedsJsonDepth())
    }

    @Test
    fun newerFormatVersionIsReported() {
        assertEquals(
            SettingsBackupDecodeResult.NewerVersion(SETTINGS_BACKUP_FORMAT_VERSION + 1),
            decodeSettingsBackup(backupFile("{}", version = SETTINGS_BACKUP_FORMAT_VERSION + 1)),
        )
    }

    @Test
    fun restoreKeepsMissingValuesIgnoresUnknownKeysAndKeepsLocalCredentials() {
        val current = buildJsonObject {
            put(
                "player_settings",
                buildJsonObject {
                    put("preferred_audio_language", encodeSyncString("tr"))
                    put("subtitle_font_size_sp", encodeSyncInt(22))
                    put("animeskip_client_id", encodeSyncString("local-client"))
                },
            )
            put("debrid_settings", buildJsonObject { put("debrid_real_debrid_api_key", encodeSyncString("local-key")) })
            put("trakt_settings_payload", """{"watchProgressSource":"NUVIO"}""")
            put("meta_screen_settings_payload", """{"showCast":true}""")
        }
        val file = backupFile(
            """{"player_settings":{
                "preferred_audio_language":{"type":"string","value":"de"},
                "animeskip_client_id":{"type":"string","value":"file-client"},
                "future_key":{"type":"int","value":1}},
            "debrid_settings":{
                "debrid_enabled":{"type":"boolean","value":true},
                "debrid_real_debrid_api_key":{"type":"string","value":"file-key"}},
            "trakt_settings_payload":"{\"watchProgressSource\":\"TRAKT\"}",
            "some_future_group":{"x":1}}""",
        )
        val envelope = assertIs<SettingsBackupDecodeResult.Success>(decodeSettingsBackup(file)).envelope

        val merged = mergeSettingsForRestore(current, envelope.settings)

        val player = merged.getValue("player_settings").jsonObject
        assertEquals(encodeSyncString("de"), player["preferred_audio_language"])
        assertEquals(encodeSyncInt(22), player["subtitle_font_size_sp"], "missing key keeps current value")
        assertEquals(encodeSyncString("local-client"), player["animeskip_client_id"], "local credential kept")
        assertEquals(encodeSyncInt(1), player["future_key"], "unknown key inside a group is passed through and ignored by storage")

        val debrid = merged.getValue("debrid_settings").jsonObject
        assertEquals(encodeSyncBoolean(true), debrid["debrid_enabled"])
        assertEquals(encodeSyncString("local-key"), debrid["debrid_real_debrid_api_key"])

        assertEquals(JsonPrimitive("""{"watchProgressSource":"TRAKT"}"""), merged["trakt_settings_payload"])
        assertEquals(JsonPrimitive("""{"showCast":true}"""), merged["meta_screen_settings_payload"], "missing group keeps current value")
        assertFalse("some_future_group" in merged)
        assertFalse("theme_settings" in merged, "group missing on both sides is left alone")
    }

    @Test
    fun credentialLikeKeysAreRecognised() {
        listOf(
            "access_token", "refreshToken", "client_secret", "password", "api_key", "apiKey",
            "Authorization", "debrid_torbox_api_key", "animeskip_client_id",
        ).forEach { assertTrue(isCredentialLikeKey(it), it) }
        listOf(
            "preferred_audio_language", "debrid_enabled", "subtitle_font_size_sp", "theme", "stream_sort_mode",
        ).forEach { assertFalse(isCredentialLikeKey(it), it) }
    }

    @Test
    fun fileNameUsesCreationDate() {
        assertEquals("settings-backup-2026-12-06.json", settingsBackupFileName("2026-12-06T10:15:30Z"))
        assertEquals("settings-backup.json", settingsBackupFileName(""))
    }
}
