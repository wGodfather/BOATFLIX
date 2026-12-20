package com.nuvio.app.features.library

import com.nuvio.app.features.settings.foldForSettingsSearch

/**
 * Keeps the saved titles whose name contains every typed word, folded the same way as the settings
 * search ("yuzuklerin" finds "Yüzüklerin Efendisi", "ISTANBUL" finds "İstanbul"). Sections are kept,
 * possibly empty, so list tabs stay where they are; a blank query returns the sections unchanged.
 */
internal fun filterLibrarySectionsByTitle(
    sections: List<LibrarySection>,
    query: String,
): List<LibrarySection> {
    val terms = query.trim().foldForSettingsSearch().split(Regex("\\s+")).filter { it.isNotBlank() }
    if (terms.isEmpty()) return sections
    return sections.map { section ->
        section.copy(
            items = section.items.filter { item ->
                val name = item.name.foldForSettingsSearch()
                terms.all { term -> name.contains(term) }
            },
        )
    }
}
