package de.mo.moeat

import de.mo.moeat.core.Cookbook
import de.mo.moeat.core.FastingPreset
import de.mo.moeat.core.FastingWindow
import de.mo.moeat.core.MealSplit
import de.mo.moeat.core.MacroPreset
import de.mo.moeat.core.MacroSplit
import de.mo.moeat.core.ManualItem
import de.mo.moeat.core.MoeatState
import de.mo.moeat.core.NutritionGoal
import de.mo.moeat.core.Settings
import de.mo.moeat.core.ShoppingListState
import de.mo.moeat.core.ShoppingState
import de.mo.moeat.core.Slot
import de.mo.moeat.core.WeekPlan
import de.mo.moeat.data.SeedLoader
import de.mo.moeat.data.Store
import java.io.ByteArrayInputStream
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DataTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun seedLoadsTheSpecifiedArraysAndToleratesSchemaExtensions() {
        val seed = SeedLoader.load { checkNotNull(javaClass.getResourceAsStream("/$it")) }
        assertEquals(25, seed.ingredients.size)
        assertEquals(12, seed.recipes.size)
        assertEquals(3, seed.stores.size)

        val extended = SeedLoader.load { path ->
            val source = checkNotNull(javaClass.getResourceAsStream("/$path"))
                .bufferedReader(Charsets.UTF_8).use { it.readText() }
            val values = Json.parseToJsonElement(source).jsonArray
            val entry = values.first().jsonObject.toMutableMap()
            entry["futureField"] = JsonPrimitive(42)
            if (path.endsWith("recipes.json")) {
                entry.remove("image")
                entry.remove("sourceUrl")
                val parts = entry.getValue("ingredients").jsonArray
                val first = JsonObject(parts.first().jsonObject + ("futurePartField" to JsonPrimitive(true)))
                entry["ingredients"] = JsonArray(listOf(first) + parts.drop(1))
            }
            if (path.endsWith("ingredients.json")) {
                entry.remove("image")
                entry.remove("gPerStk")
            }
            ByteArrayInputStream(JsonArray(listOf(JsonObject(entry)) + values.drop(1)).toString().toByteArray())
        }
        assertEquals(seed, extended)
    }

    @Test
    fun stateAndSeparateKeyRoundTripAcrossStoreInstances() {
        val directory = folder.newFolder()
        val store = Store(directory)
        assertEquals(MoeatState(), store.load())
        assertNull(store.loadGeminiKey())
        val seed = SeedLoader.load { checkNotNull(javaClass.getResourceAsStream("/$it")) }
        val week = "2026-11-23"
        val nextWeek = "2026-11-30"
        val manual = ManualItem("m1", "Frisches Brot", 0.5, "stk", true)
        val state = MoeatState(
            settings = Settings(language = "ar", stores = listOf("lidl"), onboardingDone = true,
                nutritionGoal = NutritionGoal(2000, MacroPreset.CUSTOM, MacroSplit(30, 35, 35)),
                mealSplit = MealSplit(20, 30, 30, 20), fastingWindow = FastingWindow(FastingPreset.CUSTOM, 660, 1140),
                sugarFree = true, lowCarb = true),
            foodMarks = stocked("carrot"),
            cookbooks = listOf(Cookbook("favorites", "Favoriten", setOf("eigener_reis"))),
            userRecipes = listOf(seed.recipes.first().copy(id = "eigener_reis", source = "eigen", image = "photos/reis.jpg")),
            userIngredients = listOf(seed.ingredients.first().copy(id = "spezialreis", priceCents = null)),
            weeks = mapOf(week to WeekPlan(week, listOf(Slot(0, "dinner", "eigener_reis", 2, 1.2, cooked = true))),
                nextWeek to WeekPlan(nextWeek)),
            shopping = mapOf(week to ShoppingState(setOf("rice"), setOf("oil"), listOf(manual))),
            lists = listOf(ShoppingListState("standards", "Standards", listOf(manual)), ShoppingListState("event", "Feier")),
            priceOverrides = mapOf("rice" to mapOf("lidl" to 349)),
            recipeFeedback = mapOf("eigener_reis" to 1),
        )
        val secret = "test-secret"
        store.saveGeminiKey(secret)
        store.save(state)
        val firstBytes = directory.resolve("moeat.json").readBytes()
        assertFalse(directory.resolve("moeat.bak.json").exists())
        val next = state.copy(foodMarks = emptyMap())
        store.save(next)
        assertArrayEquals(firstBytes, directory.resolve("moeat.bak.json").readBytes())

        val reloaded = Store(directory)
        assertEquals(next, reloaded.load())
        assertEquals(secret, reloaded.loadGeminiKey())
        assertTrue(directory.resolve("gemini.key").isFile)
        for (file in listOf("moeat.json", "moeat.bak.json")) {
            assertFalse(directory.resolve(file).readText().contains(secret))
            assertFalse(directory.resolve(file).readText().contains("geminiKey"))
        }
        reloaded.saveGeminiKey(null)
        assertNull(store.loadGeminiKey())
        assertEquals(next, store.load())
    }

    @Test
    fun corruptPrimaryFallsBackWithoutOverwritingGoodBackup() {
        val directory = folder.newFolder()
        val store = Store(directory)
        val original = MoeatState(foodMarks = stocked("rice"))
        store.save(original)
        store.save(MoeatState(foodMarks = stocked("oil")))
        directory.resolve("moeat.json").writeText("{")
        assertEquals(original, store.load())

        val recovered = original.copy(foodMarks = stocked("carrot"))
        store.save(recovered)
        assertEquals(recovered, store.load())
        assertTrue(directory.resolve("moeat.bak.json").readText().contains("rice"))
    }
}
