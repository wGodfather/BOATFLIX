package com.nuvio.app.core.i18n

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.w3c.dom.Element

/**
 * English and Turkish carry every text. Compose resources only fill in `%1$s` / `%1$d` and, unlike Android,
 * keep `%d`, `%%` and `\'` as they are, so such a text reaches the viewer with the raw marks in it.
 */
class StringResourceFilesTest {
    private val resources = listOf("src/commonMain/composeResources", "composeApp/src/commonMain/composeResources")
        .map(::File)
        .first(File::isDirectory)
    private val argument = Regex("""%\d+\$[sd]""")

    /** Every text by name; the forms of a plural are `name#quantity`. */
    private fun texts(directory: String): Map<String, String> = buildMap {
        File(resources, directory).listFiles { file -> file.extension == "xml" }.orEmpty().forEach { file ->
            val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).documentElement
            root.children().forEach { entry ->
                val name = entry.getAttribute("name")
                if (entry.tagName == "string") {
                    put(name, entry.textContent)
                } else {
                    entry.children().forEachIndexed { index, item ->
                        put("$name#${item.getAttribute("quantity").ifEmpty { index.toString() }}", item.textContent)
                    }
                }
            }
        }
    }

    private fun Element.children(): List<Element> =
        (0 until childNodes.length).mapNotNull { childNodes.item(it) as? Element }

    private val english = texts("values")
    private val turkish = texts("values-tr")

    @Test
    fun bothLanguagesHaveTheSameTexts() {
        assertTrue(english.size > 1_000)
        assertEquals(emptySet(), english.keys - turkish.keys, "missing in Turkish")
        assertEquals(emptySet(), turkish.keys - english.keys, "missing in English")
    }

    @Test
    fun bothLanguagesUseTheSameArguments() {
        val different = english.filter { (name, text) ->
            fun arguments(value: String) = argument.findAll(value).map { it.value }.toSet()
            arguments(text) != arguments(turkish.getValue(name))
        }
        assertEquals(emptySet(), different.keys)
    }

    @Test
    fun noTextHasMarksThatStayVisible() {
        val raw = Regex("""%[sd](?!\w)|%%|\\['"@?]""")
        val broken = (english.map { "values/${it.key}" to it.value } + turkish.map { "values-tr/${it.key}" to it.value })
            .filter { (_, text) -> raw.containsMatchIn(argument.replace(text, "")) }
        assertEquals(emptyList(), broken.map { it.first })
    }
}
