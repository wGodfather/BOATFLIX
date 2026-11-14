package com.nuvio.app.features.tmdb

import kotlin.test.Test
import kotlin.test.assertEquals

class TmdbAlternativeTitlesTest {
    @Test fun `movie response yields original alternative and translated titles without blanks`() {
        val body = """{"id":155,"title":"The Dark Knight","original_title":"The Dark Knight",
            "alternative_titles":{"titles":[{"iso_3166_1":"RU","title":"Тёмный рыцарь","type":""},{"iso_3166_1":"US","title":" ","type":""}]},
            "translations":{"translations":[{"iso_639_1":"it","data":{"title":"Il cavaliere oscuro","overview":"..."}},
                {"iso_639_1":"cs","data":{"title":"Temný rytíř"}},{"iso_639_1":"de","data":{"title":""}},{"iso_639_1":"ru","data":{"title":"Тёмный рыцарь"}}]}}"""
        assertEquals(listOf("The Dark Knight", "Тёмный рыцарь", "Il cavaliere oscuro", "Temný rytíř"), parseTmdbAlternativeTitles(body))
    }

    @Test fun `series response reads results and translated names`() {
        val body = """{"id":84773,"name":"The Lord of the Rings: The Rings of Power","original_name":"The Lord of the Rings: The Rings of Power",
            "alternative_titles":{"results":[{"iso_3166_1":"IT","title":"Il Signore degli Anelli - Gli Anelli del Potere","type":""}]},
            "translations":{"translations":[{"iso_639_1":"cs","data":{"name":"Pán prstenů: Prsteny moci","overview":""}}]}}"""
        assertEquals(listOf("The Lord of the Rings: The Rings of Power", "Il Signore degli Anelli - Gli Anelli del Potere",
            "Pán prstenů: Prsteny moci"), parseTmdbAlternativeTitles(body))
    }

    @Test fun `response without titles yields nothing`() {
        assertEquals(emptyList<String>(),parseTmdbAlternativeTitles("""{"success":false,"status_code":34}"""))
    }
}
