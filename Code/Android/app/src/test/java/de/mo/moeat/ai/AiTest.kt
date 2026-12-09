package de.mo.moeat.ai

import de.mo.moeat.core.FastingPreset
import de.mo.moeat.core.FastingWindow
import de.mo.moeat.core.MoeatState
import de.mo.moeat.core.NoPork
import de.mo.moeat.core.Settings
import de.mo.moeat.data.SeedLoader
import de.mo.moeat.data.Store
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AiTest {
    @get:Rule val folder = TemporaryFolder()

    private val seed = SeedLoader.load { checkNotNull(javaClass.getResourceAsStream("/$it")) }.ingredients

    private fun fixture(name: String): String = checkNotNull(javaClass.getResourceAsStream("/ai/$name"))
        .bufferedReader(Charsets.UTF_8).use { it.readText() }

    private fun jsonLd(file: String) = checkNotNull(parseJsonLdRecipe(fixture(file)))

    @Test
    fun parsesMetricRecipeAndPublishedNutrition() {
        val parsed = jsonLd("simple.html")
        assertEquals("Möhren & Reis", parsed.name)
        assertEquals(2, parsed.servings)
        assertEquals(10, parsed.prepMin)
        assertEquals(65, parsed.cookMin)
        val (draft, unknown) = parsed.toDraftRecipe()!!.build(seed, "import", "https://example.com/recipe")
        assertEquals("import", draft.recipe.source)
        assertEquals("https://example.com/recipe", draft.recipe.sourceUrl)
        assertEquals(listOf("Reis kochen.", "Möhren zugeben."), draft.recipe.steps.de)
        assertEquals(listOf("rice", "carrot", "salt"), draft.recipe.ingredients.map { it.id })
        assertEquals(0.5, draft.recipe.ingredients.last().qty, 0.0001)
        assertEquals("tl", draft.recipe.ingredients.last().unit)
        // Moeat computes nutrition from the ingredients even when the page gives a calorie count.
        assertEquals(de.mo.moeat.core.estimateNutrition(draft.recipe, seed.associateBy { it.id })!!.kcal, draft.recipe.nutrition.kcal, 0.0001)
        assertTrue(unknown.isEmpty())
        assertTrue(draft.warnings.isEmpty())
    }

    @Test
    fun parsesGraphAndReplacesPorkThroughoutTheDraft() {
        val parsed = jsonLd("graph.html")
        assertEquals(4, parsed.servings)
        assertEquals(25, parsed.prepMin)
        assertEquals(20, parsed.cookMin)
        val (draft, unknown) = parsed.toDraftRecipe()!!.build(seed, "import")
        assertEquals("Beef bacon rice", draft.recipe.title.en)
        assertEquals("Add beef bacon to the pan.", draft.recipe.steps.en.first())
        val replacement = unknown.single()
        assertEquals("beef bacon", replacement.name.en)
        assertEquals("meat", replacement.animal)
        assertNull(replacement.priceCents)
        assertFalse(NoPork.rejects(draft.recipe, unknown.associateBy { it.id }))
        assertTrue(draft.warnings.any { it.startsWith("Schweinefleisch") })
        assertTrue(draft.warnings.any { it.startsWith("Nährwerte") })
        assertTrue(draft.warnings.any { it.startsWith("Zutat unbekannt") })
        assertEquals("Use beef bacon and beef.", replacePork("Use beef bacon and pork.", "en"))
    }

    @Test
    fun parsesNestedHowToSectionsInOrder() {
        val parsed = jsonLd("sections.html")
        assertEquals(3, parsed.servings)
        assertEquals(31, parsed.cookMin)
        val (draft, _) = parsed.toDraftRecipe()!!.build(seed, "import")
        assertEquals(listOf("اغسل الأرز.", "قطّع الجزر.", "اطبخ الأرز مع الجزر."), draft.recipe.steps.ar)
        assertEquals(listOf("rice", "carrot"), draft.recipe.ingredients.map { it.id })
    }

    @Test
    fun durationsAndIngredientNamesHandleDifferentFormats() {
        assertEquals(1_500, durationMinutes("P1DT1H"))
        assertEquals(1, durationMinutes("PT1S"))
        assertEquals(0, durationMinutes("PT0S"))
        assertNull(durationMinutes("PT-1M"))
        assertNull(durationMinutes("half an hour"))
        val ingredients = IngredientIndex(seed)
        for (name in listOf("  MÖHREN ", "Càrrots", "جَزَر!", "Karotte")) {
            assertEquals("carrot", ingredients.find(name)?.id)
        }
        assertNull(ingredients.find("Yuzu"))
        assertNull(parseJsonLdRecipe("<script type='application/json'>{}</script>"))
    }

    @Test
    fun validatesGeminiFixtureAndKeepsNewIngredientsOnlyInTheDraft() {
        val parsed = parseAiRecipe(checkNotNull(parseGeminiResponse(fixture("gemini.json"))))
        val store = Store(folder.newFolder())
        val importer = RecipeImporter(Gemini(store), store, seed)
        val first = importer.finish(parsed, "import")
        val second = importer.finish(parsed, "ki")
        // Nothing is stored before the recipe is saved, so a discarded draft leaves no orphaned ingredients.
        assertEquals(MoeatState(), store.load())
        assertEquals(1, first.ingredients.size)
        assertNull(first.ingredients.single().priceCents)
        assertEquals(first.ingredients.single().id, first.recipe.ingredients.last().id)
        assertEquals(first.ingredients, second.ingredients)
        assertEquals(first.recipe.ingredients, second.recipe.ingredients)
        assertEquals("ki", second.recipe.source)
        assertEquals("أرز باللحم البقري", first.recipe.title.ar)
        assertEquals(500.0, first.recipe.nutrition.kcal, 0.0001)
        assertTrue(first.warnings.any { it.startsWith("Schweinefleisch") })
        assertTrue(first.warnings.any { it.startsWith("Nährwerte") })
        assertNull(parseGeminiResponse(fixture("gemini.json").replace("STOP", "SAFETY")))
    }

    @Test
    fun blocksUnsafeGelatineBeforeRegisteringIngredients() {
        val parsed = jsonLd("graph.html").copy(ingredients = listOf("200 g Yuzu", "10 g gelatin"))
        val store = Store(folder.newFolder())
        val importer = RecipeImporter(Gemini(store), store, seed)
        val exception = assertThrows(AiException::class.java) { importer.finish(parsed.toDraftRecipe()!!, "import") }
        assertEquals(AiFailure.NOT_A_RECIPE, exception.failure)
        assertEquals(MoeatState(), store.load())
    }

    @Test
    fun scanKeepsBestConfidenceForEachSeedIdAndRetainsUnmappedNames() {
        val response = checkNotNull(parseJson("""
            [{"name":"Möhren","confidence":0.6},{"name":"Yuzu","confidence":0.7},
             {"name":"جزر","confidence":0.8},{"name":"Bacon","confidence":0.9}]
        """.trimIndent()))
        val found = parseFridgeResponse(response, IngredientIndex(seed))
        assertEquals(listOf(FoundIngredient("carrot", "جزر", 0.8), FoundIngredient(null, "Yuzu", 0.7)), found)
    }

    @Test
    fun mealTargetUsesTheCoreFastingSplitAndOptionalGoal() {
        assertEquals(800, ideaMealTarget(Settings(), "lunch"))
        assertEquals(900, ideaMealTarget(Settings(fastingWindow = FastingWindow(FastingPreset.FAST_16_8)), "dinner"))
        assertNull(ideaMealTarget(Settings(nutritionGoal = null), "lunch"))
    }

    @Test
    fun missingKeyReturnsFalseForProfileTestWithoutNetwork() = runBlocking {
        val client = Gemini(Store(folder.newFolder()))
        assertFalse(client.hasKey)
        assertFalse(client.testKey())
    }
}
