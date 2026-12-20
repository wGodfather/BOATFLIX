package com.nuvio.app.features.addons

/** What a typed search means before it is sent to TMDB. */
internal sealed interface TmdbSearchQuery {
    /** Plain title text, sent as typed. */
    data class Text(val text: String) : TmdbSearchQuery

    /**
     * A title followed by a year ("dune 2021", "dune (2021)"). [title] is searched with the year filter
     * first; when that finds nothing, [original] is searched once without a year, so a title that ends in a
     * number ("blade runner 2049", "wonder woman 1984") is still found.
     */
    data class TitleWithYear(val title: String, val year: Int, val original: String) : TmdbSearchQuery

    /** An IMDb ID or an imdb.com title link. */
    data class ImdbId(val id: String) : TmdbSearchQuery

    /** A themoviedb.org movie or TV link; [media] is "movie" or "tv". */
    data class TmdbLink(val media: String, val id: String) : TmdbSearchQuery
}

private val IMDB_ID = Regex("""^(tt\d{5,10})$""", RegexOption.IGNORE_CASE)
private val IMDB_LINK = Regex("""imdb\.com/(?:[a-z]{2}(?:-[a-z]{2})?/)?title/(tt\d{5,10})""", RegexOption.IGNORE_CASE)
private val TMDB_LINK = Regex("""themoviedb\.org/(movie|tv)/(\d+)""", RegexOption.IGNORE_CASE)
private val BRACKETED_YEAR = Regex("""^(.*\S)\s*[(\[]((?:18|19|20)\d{2})[)\]]$""")
private val TRAILING_YEAR = Regex("""^(.*\S)\s+((?:18|19|20)\d{2})$""")

/**
 * A year is only split off when a title remains before it, so a query that is only a year-like title
 * ("1917", "2012") stays a title search.
 */
internal fun parseTmdbSearchQuery(raw: String): TmdbSearchQuery {
    val query = raw.trim()
    IMDB_ID.find(query)?.let { return TmdbSearchQuery.ImdbId(it.groupValues[1].lowercase()) }
    IMDB_LINK.find(query)?.let { return TmdbSearchQuery.ImdbId(it.groupValues[1].lowercase()) }
    TMDB_LINK.find(query)?.let { return TmdbSearchQuery.TmdbLink(it.groupValues[1].lowercase(), it.groupValues[2]) }
    val year = BRACKETED_YEAR.find(query) ?: TRAILING_YEAR.find(query)
    if (year != null) {
        return TmdbSearchQuery.TitleWithYear(
            title = year.groupValues[1].trim(),
            year = year.groupValues[2].toInt(),
            original = query,
        )
    }
    return TmdbSearchQuery.Text(query)
}
