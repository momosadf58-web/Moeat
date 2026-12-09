package de.mo.moeat

import de.mo.moeat.core.*
import de.mo.moeat.data.SeedLoader
import de.mo.moeat.data.Store
import java.io.ByteArrayInputStream
import java.time.LocalDate
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FixedRulesTest {
    @get:Rule val folder = TemporaryFolder()

    private val seed = SeedLoader.load { checkNotNull(javaClass.getResourceAsStream("/$it")) }
    private val monday = LocalDate.parse("2026-11-23")
    private val template = seed.recipes.first { it.id == "rice_bowl" }

    @Test
    fun seedAndLocalRecipeLoadingRejectPorkIdsNamesAndTexts() {
        val base = seed.ingredients.first { it.id == "rice" }
        val opaquePork = base.copy(id = "opaque", name = LocalizedText(de = "Schweinebauch"))
        val idPork = base.copy(id = "smoked_HAM", name = LocalizedText(de = "Aufschnitt"))
        val alternate = base.copy(id = "rinderspeck", name = LocalizedText(de = "Rinderspeck", en = "Beef bacon"))
        val fromName = template.copy(id = "named", ingredients = listOf(RecipeIngredient(opaquePork.id, 100.0, "g")))
        val fromId = template.copy(id = "id_check", ingredients = listOf(RecipeIngredient(idPork.id, 100.0, "g")))
        val fromTitle = template.copy(id = "text", title = LocalizedText(en = "Warm pancetta salad"))
        val fromSteps = template.copy(id = "steps", steps = LocalizedSteps(ar = listOf("أضف لحم الخنزير")))
        val fromNote = template.copy(id = "note", ingredients = listOf(RecipeIngredient("rice", 1.0, "g",
            note = LocalizedText(de = "mit Gelatine"))))
        val allowed = template.copy(id = "safe", title = LocalizedText(de = "Salat mit Putenschinken"),
            ingredients = listOf(RecipeIngredient(alternate.id, 100.0, "g")))
        val additions = listOf(opaquePork, idPork, alternate)
        val candidates = listOf(fromName, fromId, fromTitle, fromSteps, fromNote, allowed)
        val files = mapOf(
            "seed/ingredients.json" to Json.encodeToString(seed.ingredients + additions),
            "seed/recipes.json" to Json.encodeToString(candidates),
            "seed/stores.json" to Json.encodeToString(seed.stores),
        )
        val loaded = SeedLoader.load { ByteArrayInputStream(files.getValue(it).toByteArray()) }
        assertEquals(listOf(allowed), loaded.recipes)
        assertEquals(seed.ingredients + alternate, loaded.ingredients)

        val state = MoeatState(userIngredients = additions, userRecipes = candidates)
        val store = Store(folder.newFolder())
        store.save(state)
        assertEquals(listOf(allowed), store.load().userRecipes)
        assertEquals(listOf(alternate), store.load().userIngredients)
        assertEquals(listOf(allowed.id), Moeat(seed.copy(recipes = emptyList()), state).filterRecipes().map { it.id })
    }

    @Test
    fun defaultsSelectGeneralTargetsMealsAndMarkets() {
        val settings = Settings()
        assertEquals(listOf("aldi_sued", "lidl", "kaufland"), settings.stores)
        assertEquals(setOf("breakfast", "lunch", "dinner", "snack"), settings.mealTypes)
        assertEquals(Body(Sex.MALE, 30, 175, 75.0, 1.6, WeightGoal.KEEP), Body())
        assertEquals(NutritionGoal(2000, MacroPreset.HIGH_PROTEIN, proteinGrams = 120), settings.nutritionGoal)
        assertEquals(MacroSplit(24, 51, 25), settings.nutritionGoal?.macros)
        val service = planner(settings.copy(cookDays = setOf(0)), fourMeals())
        val actual = service.dayCalories(service.planWeek(monday), 0)
        assertEquals(mapOf("breakfast" to 400.0, "lunch" to 800.0, "snack" to 300.0, "dinner" to 500.0), actual.byMeal)
        assertEquals(2000.0, actual.totalKcal, 0.0)
        assertEquals(2000, actual.targetKcal)
    }

    @Test
    fun plannerRebalancesAcrossMealsAndStaysWithinTheDailyCapAfterBudgetSwaps() {
        val breakfast = dish("breakfast", 1000.0)
        val lunch = dish("lunch", 600.0).copy(id = "first", source = "Mo", ingredients = template.ingredients +
            RecipeIngredient("chicken", 400.0, "g"))
        val cheap = dish("lunch", 600.0).copy(id = "cheap")
        val impossible = dish("lunch", 2500.0).copy(id = "impossible")
        val settings = Settings(
            mealTypes = setOf("breakfast", "lunch"), cookDays = setOf(0, 1, 2), prepJoins = setOf(0, 1),
            nutritionGoal = NutritionGoal(1200), mealSplit = MealSplit(10, 70, 10, 10), budgetCents = 1,
        )
        val service = planner(settings, listOf(breakfast, lunch, cheap, impossible))
        val plan = service.planWeek(monday)
        assertEquals(6, plan.slots.size)
        assertEquals(setOf("cheap"), plan.slots.filter { it.mealType == "lunch" }.map { it.recipeId }.toSet())
        assertTrue(plan.slots.all { it.portionScale in 0.5..2.0 })
        for (day in settings.cookDays) {
            val calories = service.dayCalories(plan, day)
            assertEquals(500.0, calories.byMeal.getValue("breakfast"), 1e-9)
            assertTrue(calories.totalKcal in 1080.0..1200.0)
            assertEquals(1200, calories.targetKcal)
            assertTrue(service.swapCandidates(plan, "$day:lunch").none { it.recipe.id == "impossible" })
        }
    }

    @Test
    fun fastingKeepsOnlyMealsInsideTheWindowAndChangesTheSplit() {
        fun assertWindow(window: FastingWindow, expected: Map<String, Double>) {
            val settings = Settings(cookDays = setOf(0), fastingWindow = window, nutritionGoal = NutritionGoal(1800))
            val service = planner(settings, fourMeals())
            val actual = service.dayCalories(service.planWeek(monday), 0)
            assertEquals(expected.keys, actual.byMeal.keys)
            for ((meal, kcal) in expected) assertEquals(kcal, actual.byMeal.getValue(meal), 1e-9)
            assertTrue(actual.totalKcal <= 1800.0)
        }

        assertWindow(FastingWindow(FastingPreset.FAST_16_8), mapOf("lunch" to 720.0, "snack" to 270.0, "dinner" to 810.0))
        // 18:6 runs 12–18 Uhr inclusive, so dinner at 18:00 stays: 40/15/45.
        assertWindow(FastingWindow(FastingPreset.FAST_18_6), mapOf("lunch" to 720.0, "snack" to 270.0, "dinner" to 810.0))
        // Two meals split 45/55 by the spec, also when one of them is the snack.
        val twoMeals = Settings(fastingWindow = FastingWindow(FastingPreset.FAST_18_6),
            mealTypes = setOf("lunch", "snack"), nutritionGoal = NutritionGoal(1800))
        assertEquals(mapOf("lunch" to 810.0, "snack" to 990.0), twoMeals.mealTargets(twoMeals.activeMeals()))
        assertWindow(FastingWindow(FastingPreset.FAST_20_4), mapOf("dinner" to 1800.0))
        assertWindow(FastingWindow(FastingPreset.OMAD), mapOf("dinner" to 1800.0))
        assertWindow(FastingWindow(FastingPreset.CUSTOM, 720, 840), mapOf("lunch" to 1000.0))
        assertWindow(FastingWindow(FastingPreset.CUSTOM, 1020, 540), mapOf("breakfast" to 810.0, "dinner" to 990.0))
    }

    @Test
    fun sugarFreeAndLowCarbIndependentlyFilterDiscoverPlanningAndSwaps() {
        val honey = seed.ingredients.first().copy(
            id = "h1", name = LocalizedText(en = "Flower honey"), staple = false,
        )
        val plain = dish("dinner", 600.0, 5.0).copy(id = "plain")
        val sweet = plain.copy(id = "sweet", source = "Mo", ingredients = listOf(RecipeIngredient("h1", 100.0, "g")))
        val starchy = plain.copy(id = "starchy", source = "Mo", nutrition = plain.nutrition.copy(carbs = 16.0))
        val catalog = seed.copy(ingredients = seed.ingredients + honey, recipes = listOf(plain, sweet, starchy))
        val base = Settings(cookDays = setOf(0), mealTypes = setOf("dinner"), nutritionGoal = null)
        val original = WeekPlan(monday.toString(), listOf(Slot(0, "dinner", "plain", 1)))
        val cases = listOf(
            base.copy(sugarFree = true) to setOf("plain", "starchy"),
            base.copy(lowCarb = true) to setOf("plain", "sweet"),
            base.copy(sugarFree = true, lowCarb = true) to setOf("plain"),
        )
        for ((settings, expected) in cases) {
            val service = Moeat(catalog, MoeatState(settings = settings))
            assertEquals(expected, service.filterRecipes("dinner").map { it.id }.toSet())
            assertEquals(expected - "plain", service.swapCandidates(original, "0:dinner").map { it.recipe.id }.toSet())
            val planned = service.planWeek(monday).slots.single()
            assertEquals((expected - "plain").singleOrNull() ?: "plain", planned.recipeId)
            val rejected = setOf("sweet", "starchy") - expected
            for (id in rejected) assertThrows(IllegalArgumentException::class.java) {
                service.applySwap(original, "0:dinner", id)
            }
        }
    }

    @Test
    fun dailyLowCarbCapIncludesScaledMealsAndRestrictsSwaps() {
        // A snack has at most 350 kcal and 15 minutes.
        val recipes = Settings().mealTypes.map { if (it == "snack") dish(it, 300.0, 10.0).copy(cookMin = 10) else dish(it, 450.0, 15.0) }
        val lowerCarb = dish("dinner", 450.0, 5.0).copy(id = "lean_dinner")
        val settings = Settings(cookDays = setOf(0, 1), lowCarb = true, mealSplit = MealSplit(25, 25, 25, 25),
            prepJoins = setOf(0), nutritionGoal = NutritionGoal(1800))
        val service = planner(settings, recipes + lowerCarb)
        val plan = service.planWeek(monday)
        assertEquals(8, plan.slots.size)
        for (day in settings.cookDays) {
            val nutrition = service.dayNutrition(plan, day)
            assertTrue(nutrition.kcal in 1620.0..1800.0)
            assertTrue(nutrition.carbs <= 50.0)
        }
        assertEquals("lean_dinner", plan.slots.first { it.mealType == "dinner" }.recipeId)
        assertTrue(service.swapCandidates(plan, "1:dinner").isEmpty())
        assertThrows(IllegalArgumentException::class.java) { service.applySwap(plan, "1:dinner", "dinner") }
    }

    @Test
    fun mosRecipesHaveRankingBonusAndTheirOwnCookbook() {
        val ordinary = dish("dinner", 600.0)
        val classic = ordinary.copy(id = "classic", source = "Mo")
        val settings = Settings(cookDays = setOf(0), mealTypes = setOf("dinner"), nutritionGoal = null)
        val service = planner(settings, listOf(ordinary, classic))
        assertEquals("classic", service.planWeek(monday).slots.single().recipeId)
        assertEquals(Cookbook("mos_classics", "Mos Klassiker", setOf("classic")), service.mosClassics)
    }

    private fun planner(settings: Settings, recipes: List<Recipe>): Moeat =
        Moeat(seed.copy(recipes = recipes), MoeatState(settings = settings))

    private fun fourMeals(): List<Recipe> = listOf(
        dish("breakfast", 500.0), dish("lunch", 500.0), dish("snack", 300.0).copy(cookMin = 10), dish("dinner", 900.0),
    )

    private fun dish(meal: String, kcal: Double, carbs: Double = 10.0): Recipe =
        template.copy(id = meal, mealTypes = setOf(meal), nutrition = Nutrition(kcal = kcal, carbs = carbs))
}
