package com.nuvio.app.features.home

import androidx.compose.ui.text.intl.Locale
import com.nuvio.app.core.i18n.localizedMediaTypeLabel

internal fun builtInGenreCatalogDefinitions(): List<HomeCatalogDefinition> {
    val tr = Locale.current.language == "tr"
    val movies = listOf(
        Triple(28, "Aksiyon", "Action"), Triple(12, "Macera", "Adventure"),
        Triple(16, "Animasyon", "Animation"), Triple(35, "Komedi", "Comedy"),
        Triple(80, "Suç", "Crime"), Triple(99, "Belgesel", "Documentary"),
        Triple(18, "Dram", "Drama"), Triple(10751, "Aile", "Family"),
        Triple(14, "Fantastik", "Fantasy"), Triple(36, "Tarih", "History"),
        Triple(27, "Korku", "Horror"), Triple(10402, "Müzik", "Music"),
        Triple(9648, "Gizem", "Mystery"), Triple(10749, "Romantik", "Romance"),
        Triple(878, "Bilim Kurgu", "Science Fiction"), Triple(53, "Gerilim", "Thriller"),
        Triple(10752, "Savaş", "War"), Triple(37, "Western", "Western"),
    )
    val series = listOf(
        Triple(10759, "Aksiyon ve Macera", "Action & Adventure"), Triple(35, "Komedi", "Comedy"),
        Triple(18, "Dram", "Drama"), Triple(80, "Suç", "Crime"), Triple(9648, "Gizem", "Mystery"),
        Triple(10765, "Bilim Kurgu ve Fantastik", "Sci-Fi & Fantasy"), Triple(99, "Belgesel", "Documentary"),
        Triple(16, "Animasyon", "Animation"), Triple(10751, "Aile", "Family"), Triple(10762, "Çocuk", "Kids"),
    )
    return listOf("movie" to movies, "series" to series).flatMap { (type, genres) -> genres.map { (id, turkish, english) ->
        val name = if (tr) turkish else english
        HomeCatalogDefinition("boatflix:genre:$type:$id", "$name • ${localizedMediaTypeLabel(type)}", name,
            "TMDB", "", type, "genre:$id", true, "tmdb-genre-v1", tmdbGenreId = id)
    } }
}
