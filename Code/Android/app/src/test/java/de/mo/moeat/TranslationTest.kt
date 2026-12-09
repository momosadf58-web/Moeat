package de.mo.moeat

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/** Die App-Oberfläche verwendet deutsche Texte. */
class TranslationTest {
    private val res = File(requireNotNull(System.getProperty("moeat.assets"))).resolveSibling("res")
    private val placeholder = Regex("""%\d+\$[a-zA-Z]""")

    @Test
    fun theAppIsGermanOnly() {
        assertTrue("keine Texte gefunden", entries("values").size > 100)
        assertTrue(res.listFiles().orEmpty().none { it.name.startsWith("values-en") || it.name.startsWith("values-ar") })
    }

    @Test
    fun noDotChainsInAnyLanguage() {
        for (language in listOf("values")) {
            val chains = texts(language).filter { (_, text) -> " · " in text }.keys
            assertEquals("$language: Punktketten statt Kommas (DESIGN.md)", emptySet<String>(), chains)
        }
    }

    private fun entries(directory: String): Map<String, Set<String>> =
        texts(directory).mapValues { (_, text) -> placeholder.findAll(text).map { it.value }.toSet() }

    private fun texts(directory: String): Map<String, String> {
        val result = mutableMapOf<String, String>()
        val builder = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        for (file in res.resolve(directory).listFiles().orEmpty().filter { it.extension == "xml" }) {
            val children = builder.parse(file).documentElement.childNodes
            for (i in 0 until children.length) {
                val entry = children.item(i) as? Element ?: continue
                if (entry.tagName !in setOf("string", "plurals", "string-array")) continue
                if (entry.getAttribute("translatable") == "false") continue
                val key = entry.tagName + "/" + entry.getAttribute("name")
                // Arabic plural forms may say the number in words, so placeholders are compared across all forms.
                check(result.put(key, entry.textContent) == null) { "doppelt: $key in $directory" }
            }
        }
        return result
    }
}
