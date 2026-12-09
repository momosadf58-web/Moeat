package de.mo.moeat

import de.mo.moeat.core.Ingredient
import de.mo.moeat.core.MacroPreset
import de.mo.moeat.core.Moeat
import de.mo.moeat.core.MoeatState
import de.mo.moeat.core.NoPork
import de.mo.moeat.core.NutritionGoal
import de.mo.moeat.core.Recipe
import de.mo.moeat.core.Settings
import de.mo.moeat.core.estimateNutrition
import de.mo.moeat.core.grams
import de.mo.moeat.core.meetsGoldenRatio
import de.mo.moeat.data.SeedLoader
import java.io.File
import java.time.LocalDate
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Lädt die echten mitgelieferten Seed-Dateien, damit ein Formatfehler nie wieder erst am Gerät auffällt. */
class RealSeedTest {
    private val assets = File(System.getProperty("moeat.assets"))

    @Test
    fun bundledSeedLoadsAndPlansAWeek() {
        val catalog = SeedLoader.load { File(assets, it).inputStream() }
        assertTrue("zu wenige Rezepte: ${catalog.recipes.size}", catalog.recipes.size > 250)
        val plan = Moeat(catalog).planWeek(LocalDate.of(2026, 11, 23))
        assertTrue("Plan leer", plan.slots.isNotEmpty())
    }

    @Test
    fun noBundledIngredientOrRecipeIsRejectedOrBroken() {
        val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
        val ingredients = json.decodeFromString<List<Ingredient>>(File(assets, "seed/ingredients.json").readText())
        val recipes = json.decodeFromString<List<Recipe>>(File(assets, "seed/recipes.json").readText())
        val byId = ingredients.associateBy { it.id }
        assertEquals(emptyList<String>(), ingredients.filter(NoPork::rejects).map { it.id })
        assertEquals(emptyList<String>(), recipes.filter { NoPork.rejects(it, byId) }.map { it.id })
        val catalog = SeedLoader.load { File(assets, it).inputStream() }
        assertEquals(ingredients.size, catalog.usableIngredients.size)
        assertEquals(recipes.map { it.id }, catalog.usableRecipes.map { it.id })
        assertEquals(emptyList<String>(), recipes.flatMap { r -> r.ingredients.map { it.id } }.filter { it !in byId })
    }

    /** Ohne Stückgewicht rechnet die App mit 100 g pro Stück: 10 Mandeln wären 1 kg, ein Lorbeerblatt 100 g. */
    @Test
    fun everyPieceAmountHasAPieceWeight() {
        val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
        val byId = json.decodeFromString<List<Ingredient>>(File(assets, "seed/ingredients.json").readText()).associateBy { it.id }
        val recipes = json.decodeFromString<List<Recipe>>(File(assets, "seed/recipes.json").readText())
        val missing = recipes.flatMap { recipe ->
            recipe.ingredients.filter { it.unit == "stk" }.mapNotNull { byId[it.id] }
                .filter { it.baseUnit != "stk" && it.gPerStk <= 0.0 }.map { "${recipe.id}:${it.id}" }
        }
        assertEquals(emptyList<String>(), missing)
    }

    /** A lost encoding once turned Arabic notes into "?????" and German umlauts into "gro?". */
    @Test
    fun noTextLostItsCharacters() {
        val broken = Regex("""\?\?|[A-Za-zäöüß]\?[A-Za-zäöüß]|[a-zäöü]\?(?=["\s,])""")
        for (name in listOf("seed/recipes.json", "seed/ingredients.json")) {
            val hits = broken.findAll(File(assets, name).readText()).map { it.value }.toSet()
            assertEquals(name, emptySet<String>(), hits)
        }
    }

    @Test
    fun noTwoIngredientsShareAGermanNameAndEveryImageIsUsed() {
        val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
        val ingredients = json.decodeFromString<List<Ingredient>>(File(assets, "seed/ingredients.json").readText())
        val doubles = ingredients.groupBy { it.name.de.trim().lowercase() }.filterValues { it.size > 1 }
            .mapValues { (_, list) -> list.map { it.id } }
        assertEquals(emptyMap<String, List<String>>(), doubles)
        val images = ingredients.mapNotNull { it.image }.toSet()
        assertEquals(emptyList<String>(), File(assets, "img/ing").list().orEmpty().map { "ing/$it" }.filter { it !in images })
        assertEquals(emptyList<String>(), images.filterNot { File(assets, "img/$it").isFile })
    }

    /** Die Kalorien ergeben sich aus den Zutaten. Der Katalog enthält keine frittierten Rezepte. */
    @Test
    fun everyRecipesNutritionIsTheSumOfItsIngredients() {
        val catalog = SeedLoader.load { File(assets, it).inputStream() }
        val byId = catalog.ingredients.associateBy { it.id }
        val wrong = catalog.recipes.mapNotNull { recipe ->
            val computed = estimateNutrition(recipe, byId) ?: return@mapNotNull recipe.id + " (Zutat fehlt)"
            recipe.id.takeIf { Math.abs(computed.kcal - recipe.nutrition.kcal) > 1.0 || Math.abs(computed.protein - recipe.nutrition.protein) > 0.2 }
        }
        assertEquals(emptyList<String>(), wrong)
        val oily = catalog.recipes.filter { recipe ->
            recipe.ingredients.filter { it.id.endsWith("_oil") || it.id == "cooking_oil" || it.id == "ghee" }
                .sumOf { byId.getValue(it.id).grams(it.qty, it.unit) } / recipe.servings > 40.0
        }.map { it.id }
        assertEquals(emptyList<String>(), oily)
    }

    /** Im Wochenplan gilt die Eiweißregel für die meisten Hauptmahlzeiten. Jede Baukasten-Soße kommt höchstens dreimal vor. */
    @Test
    fun aRealWeekPrefersTheGoldenRuleAndVariesSauces() {
        val catalog = SeedLoader.load { File(assets, it).inputStream() }
        val settings = Settings(budgetCents = 8000, nutritionGoal = NutritionGoal(1800, MacroPreset.HIGH_PROTEIN))
        val engine = Moeat(catalog, MoeatState(settings = settings))
        val plan = engine.planWeek(LocalDate.of(2026, 11, 23))
        val mains = plan.slots.filter { it.leftoverOf == null && it.mealType in setOf("lunch", "dinner") }
            .map { engine.recipes.getValue(it.recipeId) }
        val golden = mains.count { it.meetsGoldenRatio }
        assertTrue("nur $golden von ${mains.size} Hauptmahlzeiten mit Quote <= 10", golden * 10 >= mains.size * 6)
        val sauces = mains.filter { it.id.startsWith("bk__") }.groupingBy { it.id.substringAfterLast("__") }.eachCount()
        assertTrue("Soßen wiederholt: $sauces", sauces.values.all { it <= 3 })
    }

    /** „Eiweißreich“: jede geplante Mahlzeit erfüllt die Eiweißregel (10, Lieblingsgerichte 14), und jede Mahlzeit bekommt etwas. */
    @Test
    fun highProteinPlansOnlyGoldenDishesForEveryMeal() {
        val catalog = SeedLoader.load { File(assets, it).inputStream() }
        val engine = Moeat(catalog, de.mo.moeat.core.MoeatState(settings = de.mo.moeat.core.Settings(highProtein = true, budgetCents = 15000)))
        val plan = engine.planWeek(LocalDate.of(2026, 11, 23))
        assertTrue(plan.slots.all { engine.meetsProteinRule(engine.recipes.getValue(it.recipeId)) })
        assertEquals(setOf("breakfast", "lunch", "dinner", "snack"), plan.slots.map { it.mealType }.toSet())
    }
}
