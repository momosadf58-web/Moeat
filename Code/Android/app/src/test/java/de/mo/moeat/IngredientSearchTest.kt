package de.mo.moeat

import de.mo.moeat.core.*
import de.mo.moeat.data.SeedLoader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IngredientSearchTest {
    private val seed = SeedLoader.load { java.io.File(checkNotNull(System.getProperty("moeat.assets")), it).inputStream() }
    private val byId = seed.ingredients.associateBy { it.id }

    @Test
    fun everydayNamesArabicAndMissingAccentsFindTheIngredient() {
        assertTrue(byId.getValue("lean_ground_beef").matches("hack mager"))
        assertTrue(byId.getValue("carrot").matches("Möhren"))
        assertTrue(byId.getValue("protein_wrap").matches("wrap"))
        assertTrue(byId.getValue("chicken_breast").matches("hahnchen"))
        assertTrue(byId.getValue("chicken_breast").matches("دجاج"))
        assertTrue(byId.getValue("low_fat_quark").matches("quark"))
        assertFalse(byId.getValue("carrot").matches("hack"))
    }

    /** Codex-Test 29.11.: Za'atar mit jedem Apostroph, ganze Mungbohnen. */
    @Test
    fun zaatarWithAnyApostropheAndWholeMungBeans() {
        for (query in listOf("Za'atar", "Za’atar", "zaatar", "zatar")) assertTrue(query, byId.getValue("zaatar").matches(query))
        assertTrue(byId.getValue("mung_bean").matches("mungbohnen"))
    }

    @Test
    fun mosStaplesExistAndAreNotFreshAlwaysThere() {
        for (id in alwaysSuggestions) assertTrue(id, id in byId)
        val state = MoeatState()
        for (id in listOf("egg", "milk", "butter", "chicken_breast")) assertEquals(id, StockStatus.NONE, state.status(byId.getValue(id)))
        assertEquals(StockStatus.ALWAYS_AVAILABLE, state.status(byId.getValue("salt")))
    }

    @Test
    fun directoryDairyAndEggsKeepTheirAnimalType() {
        val food = DirectoryFood("M111", "Magermilch", "Skimmed milk", "milch_eier", 35.0, 3.4, 4.9, 0.1)
        assertEquals("dairy_egg", food.toIngredient().animal)
    }

    @Test
    fun directoryEggsAreNotVegan() {
        val egg = DirectoryFood("E151100", "Putenei roh", "Turkey egg raw", "vorrat", 163.0, 13.7, 0.3, 11.9)
        assertEquals("dairy_egg", egg.toIngredient().animal)
    }
}
