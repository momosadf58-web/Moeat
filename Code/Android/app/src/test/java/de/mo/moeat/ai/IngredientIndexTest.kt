package de.mo.moeat.ai

import de.mo.moeat.data.SeedLoader
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

/** What Gemini names must land on the right catalog ingredient (live test found "Paprika" landing on the spice). */
class IngredientIndexTest {
    private val catalog = SeedLoader.load { File(checkNotNull(System.getProperty("moeat.assets")), it).inputStream() }
    private val index = IngredientIndex(catalog.ingredients)

    @Test
    fun everydayNamesBeatEnglishNamesAndIds() {
        assertEquals("red_bell_pepper", index.find("Paprika")?.id)
        assertEquals("paprika", index.find("Paprikapulver")?.id)
        assertEquals("cucumber", index.find("Gurke")?.id)
        assertEquals("chicken_breast", index.find("Hähnchenbrust")?.id)
        assertEquals("low_fat_quark", index.find("Quark")?.id)
        assertEquals("thyme", index.find("kleines Bund Thymian")?.id)
        assertEquals("orange", index.find("Bio-Orange")?.id)
        assertEquals("black_pepper", index.find("Salz und Pfeffer aus der Mühle")?.id)
        assertEquals("little_gem_lettuce", index.find("Romana Salatherz")?.id)
    }
}
