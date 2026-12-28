package com.residentsleeper.util

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class StringResourcesParityTest {

    private val placeholderRegex = Regex("%\\d+\\$[sdfox]")

    private fun findResFile(relativePath: String): File {
        val candidates = listOf(
            File(relativePath),
            File("app/$relativePath")
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("Could not locate $relativePath from working dir ${File(".").absolutePath}")
    }

    private fun parseStrings(file: File): Map<String, String> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val nodes = doc.getElementsByTagName("string")
        val map = linkedMapOf<String, String>()
        for (i in 0 until nodes.length) {
            val el = nodes.item(i) as Element
            if (el.getAttribute("translatable") == "false") continue
            map[el.getAttribute("name")] = el.textContent
        }
        return map
    }

    @Test
    fun `Polish strings contain all English keys and matching format specifiers`() {
        val enStrings = parseStrings(findResFile("src/main/res/values/strings.xml"))
        val plStrings = parseStrings(findResFile("src/main/res/values-pl/strings.xml"))

        val missingInPl = enStrings.keys - plStrings.keys
        assertThat(missingInPl).isEmpty()

        val formatMismatches = mutableListOf<String>()
        for ((key, enValue) in enStrings) {
            val plValue = plStrings[key] ?: continue
            val enPlaceholders = placeholderRegex.findAll(enValue).map { it.value }.sorted().toList()
            val plPlaceholders = placeholderRegex.findAll(plValue).map { it.value }.sorted().toList()
            if (enPlaceholders != plPlaceholders) {
                formatMismatches.add("$key: EN=$enPlaceholders vs PL=$plPlaceholders")
            }
        }
        assertThat(formatMismatches).isEmpty()
    }
}
