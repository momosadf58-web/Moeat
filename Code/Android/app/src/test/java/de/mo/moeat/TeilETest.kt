package de.mo.moeat

import de.mo.moeat.core.*
import de.mo.moeat.data.SeedLoader
import java.io.File
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class TeilETest {
    private val monday = LocalDate.parse("2026-11-23")
    private val seed = SeedLoader.load { checkNotNull(javaClass.getResourceAsStream("/$it")) }
    private val template = seed.recipes.first { it.id == "rice_bowl" }

    @Test
    fun snacksAreSmallQuickAndNeverMainDishes() {
        fun snack(id: String, kcal: Double, minutes: Int, meals: Set<String> = setOf("snack")) =
            template.copy(id = id, mealTypes = meals, prepMin = 0, cookMin = minutes, nutrition = Nutrition(kcal = kcal, carbs = 5.0))
        val recipes = listOf(snack("small", 300.0, 10), snack("heavy", 400.0, 10), snack("slow", 200.0, 20),
            snack("falafel", 300.0, 10, setOf("lunch", "snack")))
        val settings = Settings(cookDays = setOf(0), mealTypes = setOf("snack"), nutritionGoal = NutritionGoal(1800))
        val service = Moeat(seed.copy(recipes = recipes), MoeatState(settings = settings))
        assertEquals(listOf("small"), service.filterRecipes("snack").map { it.id })
        val slot = service.planWeek(monday).slots.single()
        assertEquals("small", slot.recipeId)
        // The whole day budget is open, yet the snack portion stays within 350 kcal.
        assertTrue(300.0 * slot.portionScale <= SNACK_MAX_KCAL + 1e-9)
    }

    @Test
    fun realSeedSnacksFollowTheRule() {
        val catalog = SeedLoader.load { File(System.getProperty("moeat.assets"), it).inputStream() }
        val plan = Moeat(catalog).planWeek(monday)
        val recipes = catalog.recipes.associateBy { it.id }
        val snacks = plan.slots.filter { it.mealType == "snack" }
        assertTrue(snacks.isNotEmpty())
        snacks.forEach {
            val recipe = recipes.getValue(it.recipeId)
            assertTrue(recipe.id, recipe.fitsMeal("snack") && recipe.nutrition.kcal * it.portionScale <= SNACK_MAX_KCAL + 1e-9)
        }
    }

    @Test
    fun savedDataMovesToMergedIdsAndCurrentTags() {
        val own = template.copy(id = "own", vibes = setOf("fresh", "quick"), appliances = setOf("airfryer"),
            ingredients = listOf(RecipeIngredient("condensed_milk", 100.0, "ml")))
        val state = MoeatState(
            settings = Settings(appliances = setOf("stove", "airfryer"), vibes = setOf("fiber"),
                styles = setOf("high_protein", "asian"), avoidIngredients = setOf("eggplant")),
            pantry = setOf("squash", "rice"), userRecipes = listOf(own),
            priceOverrides = mapOf("canola_oil" to mapOf("default" to 199)),
            shopping = mapOf("2026-11-23" to ShoppingState(checked = setOf("starch"), removed = setOf("white_cabbage"))),
        )
        val moved = state.withCurrentIds()
        assertEquals(setOf("stove", "air_fryer"), moved.settings.appliances)
        assertEquals(setOf("high_fiber"), moved.settings.vibes)
        assertEquals(setOf("asian"), moved.settings.styles)
        assertEquals(setOf("aubergine"), moved.avoided)
        assertEquals(setOf("pumpkin", "rice"), moved.stockIds)
        assertTrue(moved.pantry.isEmpty() && moved.settings.avoidIngredients.isEmpty())
        assertEquals(listOf("sweetened_condensed_milk"), moved.userRecipes.single().ingredients.map { it.id })
        assertEquals(setOf("light", "quick"), moved.userRecipes.single().vibes)
        assertEquals(setOf("air_fryer"), moved.userRecipes.single().appliances)
        assertEquals(mapOf("rapeseed_oil" to mapOf("default" to 199)), moved.priceOverrides)
        assertEquals(ShoppingState(checked = setOf("cornstarch"), removed = setOf("cabbage")), moved.shopping["2026-11-23"])
        // Stored data goes through the same check, so an own recipe with an old ID is kept, not dropped.
        val known = mergedIngredientIds.values.toSet()
        assertEquals(1, checkState(state, known).state.userRecipes.size)
    }

    @Test
    fun piecesAreRoundedUpOnTheShoppingList() {
        val onion = seed.ingredients.first().copy(baseUnit = "stk")
        fun shown(quantity: Double, ingredient: Ingredient = onion) =
            ShoppingItem(ingredient, quantity, 1, null, emptySet(), false).displayQuantity
        assertEquals(1.0, shown(0.4), 0.0)
        assertEquals(4.0, shown(3.2), 0.0)
        assertEquals(3.0, shown(3.0000000001), 0.0)
        assertEquals(123.5, shown(123.46, onion.copy(baseUnit = "g")), 0.0)
    }

    @Test
    fun fastPlannerTotalsMatchTheShoppingList() {
        val catalog = SeedLoader.load { File(System.getProperty("moeat.assets"), it).inputStream() }
        val service = Moeat(catalog)
        val plan = service.planWeek(monday)
        val base = service.shoppingList(plan).totalCents
        val key = plan.slots.first { it.leftoverOf == null }.key
        service.swapCandidates(plan, key, limit = 5).forEach { swap ->
            val swapped = service.applySwap(plan, key, swap.recipe.id)
            assertEquals(swap.differenceCents, service.shoppingList(swapped).totalCents - base)
        }
    }
}
