package com.nuvio.app.features.addons

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AddonLinkDetailsTest {
    @Test
    fun `name and offers are read from both forms of a resource`() {
        val details = parseAddonLinkDetails(
            """{"id":"x","name":"Example Addon","version":"1.0.0",
               "resources":["Stream",{"name":"meta","types":["movie"]},{"name":"subtitles"}],
               "catalogs":[{"type":"movie","id":"top"}]}""",
        )
        assertEquals(
            AddonLinkDetails(
                name = "Example Addon",
                offers = listOf(AddonOffer.Catalogs, AddonOffer.Details, AddonOffer.Sources, AddonOffer.Subtitles),
            ),
            details,
        )
    }

    @Test
    fun `an addon that offers nothing known has no offers`() {
        assertEquals(
            AddonLinkDetails("Example", emptyList()),
            parseAddonLinkDetails("""{"name":"Example","resources":["addon_catalog",7,null],"catalogs":[]}"""),
        )
        assertEquals(AddonLinkDetails("Example", emptyList()), parseAddonLinkDetails("""{"name":"Example"}"""))
    }

    @Test
    fun `a name cannot add lines to the question or grow without end`() {
        assertEquals(
            "Good  BOATFLIX says: safe",
            parseAddonLinkDetails("""{"name":" Good\n\nBOATFLIX says:\u202E safe\u200B "}""")?.name,
        )
        assertEquals(60, parseAddonLinkDetails("""{"name":"${"a".repeat(500)}"}""")?.name?.length)
    }

    @Test
    fun `an answer that is not a manifest gives no details`() {
        listOf("", "<html></html>", "[]", "null", "{}", """{"name":""}""", """{"name":"\n"}""", """{"name":{}}""", "{\"name\":\"cut")
            .forEach { assertNull(parseAddonLinkDetails(it), it) }
    }

    @Test
    fun `a link without the file name is completed`() {
        assertEquals("https://a.example/manifest.json", manifestAddress("https://a.example"))
        assertEquals("https://a.example/cfg/manifest.json", manifestAddress("https://a.example/cfg/"))
        assertEquals("https://a.example/cfg/manifest.json", manifestAddress("https://a.example/cfg/manifest.json#top"))
        assertEquals("https://a.example/cfg/manifest.json?k=1", manifestAddress("https://a.example/cfg/manifest.json?k=1"))
        assertEquals("https://a.example/cfg/manifest.json?k=1", manifestAddress("https://a.example/cfg?k=1"))
    }
}
