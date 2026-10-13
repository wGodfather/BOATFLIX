package com.nuvio.app.features.addons

import kotlinx.serialization.json.*

internal fun tmdbPersonMeta(person: JsonObject, role: String? = null): JsonObject = buildJsonObject {
    person["name"]?.let { put("name", it) }
    person["id"]?.let { put("tmdbId", it) }
    val character = (person["character"] as? JsonPrimitive)?.contentOrNull
        ?: ((person["roles"] as? JsonArray)?.firstOrNull() as? JsonObject)?.get("character")?.jsonPrimitive?.contentOrNull
    (role ?: character)?.let { put("role", it) }
    (person["profile_path"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.startsWith('/') }?.let {
        put("photo", "https://image.tmdb.org/t/p/w185$it")
    }
}

internal fun tmdbLogoMeta(images: JsonObject?, language: String): String? {
    val preferred = language.substringBefore('-')
    val logos = (images?.get("logos") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
    return logos.filter { (it["file_path"] as? JsonPrimitive)?.contentOrNull?.startsWith('/') == true }
        .sortedWith(compareBy<JsonObject> {
            when ((it["iso_639_1"] as? JsonPrimitive)?.contentOrNull) {
                preferred -> 0
                "en" -> 1
                null -> 2
                else -> 3
            }
        }.thenByDescending { (it["vote_average"] as? JsonPrimitive)?.doubleOrNull ?: 0.0 })
        .firstOrNull()?.get("file_path")?.jsonPrimitive?.contentOrNull
        ?.let { "https://image.tmdb.org/t/p/w500$it" }
}
