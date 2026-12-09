package de.mo.moeat.ui

import de.mo.moeat.core.LocalizedText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchTest {
    private val title = LocalizedText("Hähnchen-Curry", "Chicken curry", "كاري الدجاج")
    private val rice = LocalizedText("Basmatireis", "Basmati rice", "أرز بسمتي")

    @Test
    fun allWordsMustMatchAcrossTitleIngredientsAndLanguages() {
        assertTrue(matchesSearch(searchWords("hähnchen reis"), listOf(title, rice)))
        assertTrue(matchesSearch(searchWords("Chicken"), listOf(title, rice)))
        assertTrue(matchesSearch(searchWords("أرز"), listOf(title, rice)))
        assertTrue(matchesSearch(searchWords("indisch"), listOf(title), "Indian", "Indisch"))
        assertFalse(matchesSearch(searchWords("hähnchen nudeln"), listOf(title, rice)))
    }

    @Test
    fun blanksAreIgnored() {
        assertEquals(listOf("a", "b"), searchWords("  A   b "))
        assertEquals(emptyList<String>(), searchWords("   "))
    }
}
