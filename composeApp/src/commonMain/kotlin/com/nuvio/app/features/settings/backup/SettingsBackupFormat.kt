package com.nuvio.app.features.settings.backup

import com.nuvio.app.core.sync.PROFILE_DEBRID_SETTINGS_FEATURE
import com.nuvio.app.core.sync.PROFILE_MDBLIST_SETTINGS_FEATURE
import com.nuvio.app.core.sync.PROFILE_PLAYER_SETTINGS_FEATURE
import com.nuvio.app.core.sync.PROFILE_TMDB_SETTINGS_FEATURE
import com.nuvio.app.core.sync.isWellFormedSyncEntry
import com.nuvio.app.core.sync.withoutProfileCredentials
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

/*
 * Settings backup file: a small envelope around the same per-feature payloads the account
 * sync sends (see ProfileSettingsSync). Everything here is pure so it can be unit tested.
 */

internal const val SETTINGS_BACKUP_FORMAT = "boatflix-settings-backup"
/** 1: settings only. 2: also [KEY_DATA]. A version 1 app refuses a version 2 file as made by a newer app. */
internal const val SETTINGS_BACKUP_FORMAT_VERSION = 2
private const val FIRST_VERSION_WITH_DATA = 2

private const val KEY_FORMAT = "format"
private const val KEY_FORMAT_VERSION = "format_version"
private const val KEY_APP_VERSION = "app_version"
private const val KEY_CREATED_AT = "created_at"
private const val KEY_SETTINGS = "settings"
private const val KEY_DATA = "data"

internal enum class SettingsBackupValueType { OBJECT, STRING }

/** One settings group of the backup, named like the field of the account sync blob. */
internal data class SettingsBackupFeature(
    val key: String,
    val type: SettingsBackupValueType,
)

/**
 * The groups a backup carries. Same keys as the account sync blob, except
 * `custom_poster_url_pattern`, which is left out because poster service URLs
 * usually embed a personal API key. The last two are not in that blob: the Home layout has its own
 * sync and the P2P settings have none. An app that does not know a group ignores it.
 */
internal val SettingsBackupFeatures: List<SettingsBackupFeature> = listOf(
    SettingsBackupFeature("theme_settings", SettingsBackupValueType.OBJECT),
    SettingsBackupFeature("poster_card_style_settings_payload", SettingsBackupValueType.STRING),
    SettingsBackupFeature("custom_poster_enabled_screens", SettingsBackupValueType.STRING),
    SettingsBackupFeature("card_depth_style_settings_payload", SettingsBackupValueType.STRING),
    SettingsBackupFeature(PROFILE_PLAYER_SETTINGS_FEATURE, SettingsBackupValueType.OBJECT),
    SettingsBackupFeature("stream_badge_settings", SettingsBackupValueType.OBJECT),
    SettingsBackupFeature(PROFILE_DEBRID_SETTINGS_FEATURE, SettingsBackupValueType.OBJECT),
    SettingsBackupFeature(PROFILE_TMDB_SETTINGS_FEATURE, SettingsBackupValueType.OBJECT),
    SettingsBackupFeature(PROFILE_MDBLIST_SETTINGS_FEATURE, SettingsBackupValueType.OBJECT),
    SettingsBackupFeature("meta_screen_settings_payload", SettingsBackupValueType.STRING),
    SettingsBackupFeature("collection_mobile_settings_payload", SettingsBackupValueType.STRING),
    SettingsBackupFeature("continue_watching_settings_payload", SettingsBackupValueType.STRING),
    SettingsBackupFeature("trakt_settings_payload", SettingsBackupValueType.STRING),
    SettingsBackupFeature("trakt_comments_settings", SettingsBackupValueType.OBJECT),
    SettingsBackupFeature("notifications_settings", SettingsBackupValueType.OBJECT),
    SettingsBackupFeature(HOME_LAYOUT_FEATURE_KEY, SettingsBackupValueType.STRING),
    SettingsBackupFeature(P2P_FEATURE_KEY, SettingsBackupValueType.OBJECT),
)

/** Groups whose entries are not `{type,value}` sync entries but plain values. */
private const val NOTIFICATIONS_FEATURE_KEY = "notifications_settings"

/** Deeper JSON than this is treated as damaged; real backups nest about five levels. */
internal const val SETTINGS_BACKUP_MAX_JSON_DEPTH = 32

private val featuresByKey: Map<String, SettingsBackupFeature> = SettingsBackupFeatures.associateBy { it.key }

internal data class SettingsBackupEnvelope(
    val formatVersion: Int,
    val appVersion: String,
    val createdAt: String,
    val settings: JsonObject,
    /** Null for a settings-only file. */
    val data: SettingsBackupData? = null,
)

internal sealed interface SettingsBackupDecodeResult {
    data class Success(val envelope: SettingsBackupEnvelope) : SettingsBackupDecodeResult
    /** Valid JSON, but not a settings backup of this app. */
    data object WrongFile : SettingsBackupDecodeResult
    /** Written by a newer app version with a format this version does not know. */
    data class NewerVersion(val formatVersion: Int) : SettingsBackupDecodeResult
    /** Not JSON, truncated, or a known group has the wrong shape. */
    data object Unreadable : SettingsBackupDecodeResult
}

private val credentialMarkers = listOf(
    "token",
    "secret",
    "password",
    "passwd",
    "apikey",
    "authorization",
    "refresh",
    "clientid",
    "cookie",
    "credential",
)

/** True for keys such as `access_token`, `apiKey`, `debrid_x_api_key` or `pending_device_authorization_y`. */
internal fun isCredentialLikeKey(key: String): Boolean {
    val normalized = key.lowercase().filter { it.isLetterOrDigit() }
    return credentialMarkers.any { it in normalized }
}

/** Bounded recursion: never descends more than [limit] levels, so it is safe on hostile input. */
internal fun JsonElement.exceedsJsonDepth(limit: Int = SETTINGS_BACKUP_MAX_JSON_DEPTH): Boolean = when (this) {
    is JsonObject -> limit <= 0 || values.any { it.exceedsJsonDepth(limit - 1) }
    is JsonArray -> limit <= 0 || any { it.exceedsJsonDepth(limit - 1) }
    else -> false
}

/** The same limit on JSON text, counted from its brackets without parsing it. */
private fun String.exceedsJsonTextDepth(limit: Int = SETTINGS_BACKUP_MAX_JSON_DEPTH): Boolean {
    var depth = 0
    var inString = false
    var escaped = false
    for (char in this) {
        if (inString) {
            when {
                escaped -> escaped = false
                char == '\\' -> escaped = true
                char == '"' -> inString = false
            }
            continue
        }
        when (char) {
            '"' -> inString = true
            '[', '{' -> if (++depth > limit) return true
            ']', '}' -> if (depth > 0) depth--
        }
    }
    return false
}

/** Only call on elements that passed [exceedsJsonDepth]. */
internal fun JsonElement.withoutCredentialKeys(): JsonElement = when (this) {
    is JsonObject -> JsonObject(
        filterKeys { !isCredentialLikeKey(it) }.mapValues { (_, value) -> value.withoutCredentialKeys() },
    )
    is JsonArray -> JsonArray(map { it.withoutCredentialKeys() })
    else -> this
}

/**
 * Payload strings that hold JSON are cleaned the same way; other strings are kept as they are.
 * Null when the embedded JSON is nested too deeply.
 */
private fun sanitizeStringPayload(value: String): String? {
    // Checked on the text first: the parser recurses too, and text it gives up on would be kept as it is.
    if (value.exceedsJsonTextDepth()) return null
    val parsed = runCatching { Json.parseToJsonElement(value) }.getOrNull() ?: return value
    if (parsed !is JsonObject && parsed !is JsonArray) return value
    if (parsed.exceedsJsonDepth()) return null
    val cleaned = parsed.withoutCredentialKeys()
    return if (cleaned == parsed) value else cleaned.toString()
}

private fun sanitizeFeatureValue(feature: SettingsBackupFeature, value: JsonElement): JsonElement? =
    when (feature.type) {
        SettingsBackupValueType.OBJECT -> {
            val payload = value as? JsonObject ?: return null
            if (payload.exceedsJsonDepth()) return null
            withoutProfileCredentials(feature.key, payload).withoutCredentialKeys()
        }
        SettingsBackupValueType.STRING -> {
            val primitive = value as? JsonPrimitive ?: return null
            if (!primitive.isString) return null
            sanitizeStringPayload(primitive.content)
                ?.let { if (feature.key == HOME_LAYOUT_FEATURE_KEY) homeLayoutForBackup(it) else it }
                ?.let(::JsonPrimitive)
        }
    }

/**
 * Keeps only the known settings groups and removes every credential: first with the sync
 * credential policy, then any key that looks like a credential, at any depth.
 */
internal fun sanitizeSettingsForBackup(rawSettings: JsonObject): JsonObject = buildJsonObject {
    SettingsBackupFeatures.forEach { feature ->
        val value = rawSettings[feature.key] ?: return@forEach
        sanitizeFeatureValue(feature, value)?.let { put(feature.key, it) }
    }
}

internal fun encodeSettingsBackup(
    rawSettings: JsonObject,
    appVersion: String,
    createdAt: String,
    data: SettingsBackupData = SettingsBackupData(),
): String {
    val envelope = buildJsonObject {
        put(KEY_FORMAT, SETTINGS_BACKUP_FORMAT)
        put(KEY_FORMAT_VERSION, SETTINGS_BACKUP_FORMAT_VERSION)
        put(KEY_APP_VERSION, appVersion)
        put(KEY_CREATED_AT, createdAt)
        put(KEY_SETTINGS, sanitizeSettingsForBackup(rawSettings))
        put(KEY_DATA, encodeSettingsBackupData(data))
    }
    return envelope.toString()
}

internal fun decodeSettingsBackup(text: String): SettingsBackupDecodeResult {
    val root = runCatching { Json.parseToJsonElement(text.trim().removePrefix(Char(0xFEFF).toString())) }.getOrNull()
        ?: return SettingsBackupDecodeResult.Unreadable
    if (root !is JsonObject) return SettingsBackupDecodeResult.WrongFile
    if (root.exceedsJsonDepth()) return SettingsBackupDecodeResult.Unreadable

    val format = (root[KEY_FORMAT] as? JsonPrimitive)?.takeIf { it.isString }?.content
    if (format != SETTINGS_BACKUP_FORMAT) return SettingsBackupDecodeResult.WrongFile

    val version = (root[KEY_FORMAT_VERSION] as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull
        ?: return SettingsBackupDecodeResult.Unreadable
    if (version < 1) return SettingsBackupDecodeResult.Unreadable
    if (version > SETTINGS_BACKUP_FORMAT_VERSION) return SettingsBackupDecodeResult.NewerVersion(version)

    val settings = root[KEY_SETTINGS] as? JsonObject ?: return SettingsBackupDecodeResult.Unreadable
    // A known group with the wrong shape means the file is damaged: reject all of it.
    settings.forEach { (key, value) ->
        val feature = featuresByKey[key] ?: return@forEach
        if (!isWellFormedGroup(feature, value)) return SettingsBackupDecodeResult.Unreadable
        if (sanitizeFeatureValue(feature, value) == null) return SettingsBackupDecodeResult.Unreadable
    }

    val rawData = root[KEY_DATA].takeIf { version >= FIRST_VERSION_WITH_DATA }
    val data = rawData?.let { decodeSettingsBackupData(it) ?: return SettingsBackupDecodeResult.Unreadable }

    return SettingsBackupDecodeResult.Success(
        SettingsBackupEnvelope(
            formatVersion = version,
            appVersion = (root[KEY_APP_VERSION] as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty(),
            createdAt = (root[KEY_CREATED_AT] as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty(),
            settings = sanitizeSettingsForBackup(settings),
            data = data,
        ),
    )
}

/**
 * Object groups must hold the exact shape the storage replace functions read: `{type,value}`
 * sync entries, or for notifications plain booleans. Anything else would wipe stored values
 * (including API keys) during replace, so such a file is rejected before anything is written.
 */
private fun isWellFormedGroup(feature: SettingsBackupFeature, value: JsonElement): Boolean {
    if (feature.type != SettingsBackupValueType.OBJECT) return true
    val group = value as? JsonObject ?: return false
    return if (feature.key == NOTIFICATIONS_FEATURE_KEY) {
        group.values.all { it is JsonPrimitive && !it.isString && it.booleanOrNull != null }
    } else {
        group.keys.all { group.isWellFormedSyncEntry(it) }
    }
}

/**
 * The settings to apply on restore, one value per known group. Groups missing from the
 * backup keep their current value; inside an object group, keys missing from the backup
 * keep their current value too. Unknown groups and credential keys in the backup are
 * ignored, so the current credentials stay as they are.
 */
internal fun mergeSettingsForRestore(current: JsonObject, backup: JsonObject): JsonObject {
    val cleanBackup = sanitizeSettingsForBackup(backup)
    return buildJsonObject {
        SettingsBackupFeatures.forEach { feature ->
            val currentValue = current[feature.key]
            val backupValue = cleanBackup[feature.key]
            val merged = when {
                backupValue == null -> currentValue
                feature.type == SettingsBackupValueType.OBJECT -> {
                    val base = currentValue as? JsonObject ?: JsonObject(emptyMap())
                    JsonObject(base + (backupValue as JsonObject))
                }
                feature.key == HOME_LAYOUT_FEATURE_KEY -> JsonPrimitive(
                    mergeHomeLayouts(
                        current = (currentValue as? JsonPrimitive)?.content.orEmpty(),
                        backup = (backupValue as JsonPrimitive).content,
                    ),
                )
                else -> backupValue
            }
            merged?.let { put(feature.key, it) }
        }
    }
}

/** `settings-backup-2026-12-06.json` for an ISO-8601 creation time. */
internal fun settingsBackupFileName(createdAt: String): String {
    val date = createdAt.take(10).takeIf { Regex("""\d{4}-\d{2}-\d{2}""").matches(it) }
    return if (date != null) "settings-backup-$date.json" else "settings-backup.json"
}
