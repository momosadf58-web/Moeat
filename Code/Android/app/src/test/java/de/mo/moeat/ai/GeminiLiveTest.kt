package de.mo.moeat.ai

import de.mo.moeat.core.MoeatState
import de.mo.moeat.core.NoPork
import de.mo.moeat.core.Settings
import de.mo.moeat.core.estimateNutrition
import de.mo.moeat.data.SeedLoader
import de.mo.moeat.data.Store
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Talks to the real Gemini API with the app's own AI classes. Runs only when the environment variable
 * GEMINI_KEY is set; the key lives in a temporary folder for the test run and never in the project.
 * Test photos come from MOEAT_TEST_PHOTOS (folder with kuehlschrank.jpg and rezeptseite.jpg).
 */
class GeminiLiveTest {
    @get:Rule val folder = TemporaryFolder()
    private val key = System.getenv("GEMINI_KEY")
    private val catalog = SeedLoader.load { File(System.getProperty("moeat.assets"), it).inputStream() }
    private val ingredients = catalog.ingredients.associateBy { it.id }

    private fun store(): Store {
        assumeTrue("GEMINI_KEY fehlt", !key.isNullOrBlank())
        return Store(folder.newFolder()).apply { saveGeminiKey(key); save(MoeatState()) }
    }

    private fun report(title: String, draft: ImportDraft) {
        val recipe = draft.recipe
        val known = ingredients + draft.ingredients.associateBy { it.id }
        val computed = estimateNutrition(recipe, known)
        println("=== $title: ${recipe.title.de} (${recipe.servings} Portionen, ${recipe.mealTypes})")
        recipe.ingredients.forEach { part ->
            println("  - ${part.qty} ${part.unit} ${known[part.id]?.name?.de ?: part.id}${if (draft.ingredients.any { it.id == part.id }) " [neu]" else ""}")
        }
        println("  Nährwerte je Portion: ${recipe.nutrition} | aus Zutaten: $computed")
        recipe.nutrition.protein.takeIf { it > 0 }?.let { println("  Quote: ${"%.1f".format(recipe.nutrition.kcal / it)} kcal/g Eiweiß") }
        println("  Schritte: ${recipe.steps.de.size}, erster: ${recipe.steps.de.firstOrNull()}")
        if (draft.warnings.isNotEmpty()) println("  Hinweise: ${draft.warnings}")
        assertTrue("Schwein im Entwurf", !NoPork.rejects(recipe, known))
        assertTrue("keine Zutaten", recipe.ingredients.isNotEmpty())
    }

    @Test
    fun keyWorks() = runBlocking {
        assertTrue(Gemini(store()).testKey())
        println("=== Schlüssel: gültig")
    }

    @Test
    fun recipeIdeaFromPrompt() = runBlocking {
        val store = store()
        val importer = RecipeImporter(Gemini(store), store, catalog.ingredients)
        val draft = RecipeIdea(Gemini(store), importer).generate("Hähnchen mit Reis in Currysoße, eiweißreich und kalorienarm",
            "lunch", Settings(), setOf("tofu", "lamb", "goat_cheese", "shrimp"))
        report("Rezeptidee", draft)
    }

    @Test
    fun importFromText() = runBlocking {
        val store = store()
        val text = """
            Mein Lieblings-Shakshuka für 2: 1 Zwiebel, 1 rote Paprika, 1 Dose gehackte Tomaten, 4 Eier,
            1 TL Kreuzkümmel, 1 TL Paprikapulver, etwas Olivenöl, Salz, Pfeffer, Petersilie.
            Zwiebel und Paprika anbraten, Tomaten und Gewürze dazu, 10 Minuten köcheln, Mulden machen,
            Eier hineingleiten lassen und zugedeckt 6 Minuten stocken lassen. Mit Petersilie bestreuen.
        """.trimIndent()
        report("Import aus Text", RecipeImporter(Gemini(store), store, catalog.ingredients).fromText(text))
    }

    @Test
    fun importFromLink() = runBlocking {
        val store = store()
        val url = "https://www.themealdb.com/meal/52772"
        report("Import aus Link", RecipeImporter(Gemini(store), store, catalog.ingredients).fromLink(url))
    }

    @Test
    fun importFromCookbookPhoto() = runBlocking {
        val store = store()
        val photo = File(System.getenv("MOEAT_TEST_PHOTOS") ?: "", "rezeptseite.jpg")
        assumeTrue(photo.isFile)
        report("Import aus Foto", RecipeImporter(Gemini(store), store, catalog.ingredients).fromPhotos(listOf(photo.readBytes())))
    }

    @Test
    fun fridgeScan() = runBlocking {
        val store = store()
        val photo = File(System.getenv("MOEAT_TEST_PHOTOS") ?: "", "kuehlschrank.jpg")
        assumeTrue(photo.isFile)
        val found = FridgeScanner(Gemini(store), catalog.ingredients).scan(listOf(photo.readBytes()))
        println("=== Kühlschrank-Scan: ${found.size} Lebensmittel")
        found.forEach { println("  - ${it.name} (${"%.2f".format(it.confidence)}) -> ${it.ingredientId ?: "nicht im Katalog"}") }
        assertTrue(found.isNotEmpty())
    }

    @Test
    fun foodImage() = runBlocking {
        val store = store()
        val image = FoodImages(store).create("Hähnchen in Currysoße mit Kartoffeln und Brokkoli")
        println("=== KI-Bild: ${image?.size ?: 0} Bytes")
        image?.let { File(System.getenv("MOEAT_TEST_PHOTOS") ?: folder.root.path, "ki-bild.png").writeBytes(it) }
        // Without image quota (free tier) the app simply keeps its drawn plates; that is not a test failure.
        assumeTrue("kein Bild-Kontingent", image != null)
        assertTrue(image!!.size > 1000)
    }
}
