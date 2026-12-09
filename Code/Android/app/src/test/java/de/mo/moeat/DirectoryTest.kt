package de.mo.moeat

import de.mo.moeat.core.Directory
import de.mo.moeat.core.NoPork
import de.mo.moeat.core.isUsable
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The bundled BLS food directory: clean, usable and searchable. */
class DirectoryTest {
    private val text = File(System.getProperty("moeat.assets"), "seed/directory.json").readText()
    private val foods = Directory.parse(text)

    @Test
    fun noEntryNamesPorkSoNothingIsDroppedAtLoad() {
        val raw = Json.parseToJsonElement(text).jsonArray.map { it.jsonArray[1].jsonPrimitive.content to it.jsonArray[2].jsonPrimitive.content }
        val pork = raw.filter { (de, en) -> NoPork.mentions(de) || NoPork.mentions(en) }.map { it.first }
        assertEquals(emptyList<String>(), pork)
        assertTrue("zu wenige Lebensmittel: ${foods.size}", foods.size > 2000)
    }

    @Test
    fun everyFoodBecomesAUsableIngredient() {
        val broken = foods.map { it.toIngredient() }.filterNot { it.isUsable() && !NoPork.rejects(it) }.map { it.id }
        assertEquals(emptyList<String>(), broken)
    }

    @Test
    fun searchFindsEverydayFoodsByAnyWordOrder() {
        assertTrue(Directory.search(foods, "skyr").isNotEmpty())
        assertTrue(Directory.search(foods, "pute brust").any { "Pute" in it.de && "Brust" in it.de })
        assertTrue(Directory.search(foods, "brust pute").isNotEmpty())
        assertTrue(Directory.search(foods, "a").isEmpty())
    }
}
