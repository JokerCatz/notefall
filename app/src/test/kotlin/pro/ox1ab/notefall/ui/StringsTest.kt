package pro.ox1ab.notefall.ui

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/** The translations keep step with the English strings: the same names, the same placeholders. */
class StringsTest {
    /**
     * Each translatable string or plural of a language, with the placeholders of each plural
     * quantity; a string has the one quantity "".
     */
    private fun read(folder: String): Map<String, Map<String, Set<String>>> {
        // Unit tests run in the module's directory.
        val file = File("src/main/res/$folder/strings.xml")
        val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).documentElement
        return root.elements().filter { it.getAttribute("translatable") != "false" }.associate { element ->
            val texts = if (element.tagName == "plurals") {
                element.elements().associate { it.getAttribute("quantity") to it.textContent }
            } else {
                mapOf("" to element.textContent)
            }
            "${element.tagName} ${element.getAttribute("name")}" to texts.mapValues { placeholders(it.value) }
        }
    }

    private fun Element.elements() = (0 until childNodes.length).mapNotNull { childNodes.item(it) as? Element }

    private fun placeholders(text: String) = Regex("""%\d\$[.\d]*[a-z]""").findAll(text).map { it.value }.toSet()

    /** A language need not have every quantity of English, but each it has takes what English takes there. */
    private fun assertMatchesEnglish(folder: String) {
        val english = read("values")
        val other = read(folder)
        assertEquals(english.keys, other.keys)
        for ((name, quantities) in other) {
            val source = english.getValue(name)
            assertTrue("$name has no \"other\"", "other" in quantities || "" in quantities)
            for ((quantity, found) in quantities) {
                assertEquals("$name $quantity", source[quantity] ?: source["other"], found)
            }
        }
    }

    @Test
    fun traditionalChineseMatchesEnglish() = assertMatchesEnglish("values-b+zh+Hant")

    @Test
    fun simplifiedChineseMatchesEnglish() = assertMatchesEnglish("values-b+zh+Hans")
}
