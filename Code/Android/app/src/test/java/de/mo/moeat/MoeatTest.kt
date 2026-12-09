package de.mo.moeat

import de.mo.moeat.core.BudgetStatus
import de.mo.moeat.core.Diet
import de.mo.moeat.core.FoodMark
import de.mo.moeat.core.FoodPreference
import de.mo.moeat.core.Extra
import de.mo.moeat.core.ManualItem
import de.mo.moeat.core.Moeat
import de.mo.moeat.core.MoeatState
import de.mo.moeat.core.NutritionGoal
import de.mo.moeat.core.PantryGroup
import de.mo.moeat.core.Settings
import de.mo.moeat.core.ShoppingState
import de.mo.moeat.core.Slot
import de.mo.moeat.core.WeekPlan
import de.mo.moeat.core.toBase
import de.mo.moeat.data.SeedLoader
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class MoeatTest {
    private val monday = LocalDate.parse("2026-11-23")
    private val week = monday.toString()
    private val seed = SeedLoader.load { checkNotNull(javaClass.getResourceAsStream("/$it")) }
    private val allAppliances = setOf("stove", "oven")
    private val baseSettings = Settings(stores = listOf("aldi_sued"), mealTypes = setOf("dinner"), nutritionGoal = null)

    @Test
    fun hardFiltersUseIngredientsAndMealType() {
        fun menu(settings: Settings, marks: Map<String, FoodMark> = emptyMap()): Set<String> {
            val plan = WeekPlan(week, listOf(Slot(0, "dinner", "rice_bowl", 1)))
            val service = Moeat(seed, MoeatState(settings = settings, foodMarks = marks))
            return service.swapCandidates(plan, "0:dinner").mapTo(hashSetOf()) { it.recipe.id }
        }

        val settings = baseSettings.copy(appliances = allAppliances)
        val all = menu(settings)
        assertTrue(all.containsAll(setOf("chicken_rice", "salmon_spinach", "spinach_eggs", "tofu_pan")))
        assertFalse("oats_milk" in all)
        val vegetarian = menu(settings.copy(diet = Diet.VEGETARIAN))
        assertTrue("spinach_eggs" in vegetarian)
        assertFalse("salmon_spinach" in vegetarian)
        assertFalse("chicken_rice" in vegetarian)
        val vegan = menu(settings.copy(diet = Diet.VEGAN))
        assertEquals(setOf("lentil_rice", "tofu_pan", "chickpea_soup"), vegan)
        val pescetarian = menu(settings.copy(diet = Diet.PESCETARIAN))
        assertTrue("salmon_spinach" in pescetarian)
        assertFalse("chicken_rice" in pescetarian)
        assertEquals(setOf("salmon_spinach", "spinach_eggs", "tofu_pan"), menu(settings.copy(diet = Diet.KETO)))
        assertFalse("salmon_spinach" in menu(settings.copy(allergies = setOf("fish"))))
        // A disliked side ingredient (onion) is left out ("ohne Zwiebel"); a disliked main ingredient blocks the dish.
        assertTrue("tofu_pan" in menu(settings, mapOf("onion" to FoodMark(preference = FoodPreference.DISLIKE))))
        assertFalse("tofu_pan" in menu(settings, mapOf("tofu" to FoodMark(preference = FoodPreference.DISLIKE))))
        assertFalse("tofu_pan" in menu(settings, mapOf("onion" to FoodMark(preference = FoodPreference.BLOCKED))))
        assertFalse("salmon_spinach" in menu(settings.copy(appliances = setOf("stove"))))
        assertFalse("chicken_rice" in menu(settings.copy(appliances = emptySet())))
        assertEquals(emptyList<Slot>(), Moeat(seed, MoeatState(settings = settings.copy(
            cookDays = setOf(0), diet = Diet.VEGAN, appliances = emptySet(),
        ))).planWeek(monday).slots)
    }

    @Test
    fun fillsEveryRequestedSlotDeterministically() {
        val settings = baseSettings.copy(
            cookDays = setOf(5, 1, 0),
            mealTypes = setOf("breakfast", "lunch", "dinner", "snack"),
            appliances = allAppliances,
        )
        val state = MoeatState(settings = settings)
        val first = Moeat(seed, state).planWeek(monday)
        val reordered = seed.copy(recipes = seed.recipes.reversed())
        assertEquals(first, Moeat(reordered, state).planWeek(monday))
        val keys = settings.cookDays.flatMap { day -> settings.mealTypes.map { "$day:$it" } }
        assertEquals(keys.size, first.slots.size)
        assertEquals(keys.toSet(), first.slots.map { it.key }.toSet())
        assertEquals(3, first.slots.filter { it.mealType == "dinner" }.map { it.recipeId }.distinct().size)
    }

    @Test
    fun rankFavorsMatchingStylesButAvoidsLastWeeksRecipe() {
        val recipe = seed.recipes.first { it.id == "rice_bowl" }
        val subset = seed.copy(recipes = listOf(recipe, recipe.copy(id = "style_match", cuisine = "asian")))
        val settings = baseSettings.copy(cookDays = setOf(0), styles = setOf("asian"))
        val state = MoeatState(settings = settings)
        val preferred = Moeat(subset, state).planWeek(monday)
        assertEquals("style_match", preferred.slots.single().recipeId)
        val previous = monday.minusWeeks(1).toString()
        val withHistory = state.copy(weeks = mapOf(previous to preferred.copy(weekStart = previous)))
        assertEquals("rice_bowl", Moeat(subset, withHistory).planWeek(monday).slots.single().recipeId)
    }

    @Test
    fun mealPrepShopsOnlyTheCookingBatchAndSwapsTheWholeGroup() {
        val settings = baseSettings.copy(cookDays = setOf(0, 1, 2), prepJoins = setOf(0, 1), adults = 1, kids = 3)
        val subset = seed.copy(recipes = seed.recipes.filter { it.id in setOf("rice_bowl", "lentil_rice") })
        val service = Moeat(subset, MoeatState(settings = settings, recipeFeedback = mapOf("rice_bowl" to 1)))
        val plan = service.planWeek(monday)
        val root = plan.slots.first()
        assertEquals("rice_bowl", root.recipeId)
        assertEquals(listOf(9, 3, 3), plan.slots.map { it.servings })
        assertEquals(listOf(null, "0:dinner", "0:dinner"), plan.slots.map { it.leftoverOf })
        val list = service.shoppingList(plan)
        assertEquals(list, service.shoppingList(plan.copy(slots = listOf(root))))
        assertEquals(1350.0, list.itemsByAisle.getValue("Vorrat").single().quantity, 0.0)
        assertEquals(service.dayNutrition(plan, 0), service.dayNutrition(plan, 2))
        val swap = service.swapCandidates(plan, "2:dinner").single()
        val swapped = service.applySwap(plan, "2:dinner", swap.recipe.id)
        assertEquals(listOf("lentil_rice", "lentil_rice", "lentil_rice"), swapped.slots.map { it.recipeId })
        assertEquals(plan.slots.map { it.leftoverOf }, swapped.slots.map { it.leftoverOf })
        assertEquals(swap.differenceCents, service.shoppingList(swapped).totalCents - list.totalCents)
    }

    @Test
    fun mealPrepCapsGroupsAtFiveAndLeavesBreakfastAndSnacksIndependent() {
        val settings = baseSettings.copy(
            prepJoins = (0..5).toSet(), mealTypes = setOf("breakfast", "dinner", "snack"), budgetCents = 20_000,
        )
        val plan = Moeat(seed, MoeatState(settings = settings)).planWeek(monday)
        assertEquals(21, plan.slots.size)
        assertTrue(plan.slots.filter { it.mealType != "dinner" }.all { it.leftoverOf == null })
        assertEquals(listOf(null, "0:dinner", "0:dinner", "0:dinner", "0:dinner", null, "5:dinner"),
            plan.slots.filter { it.mealType == "dinner" }.map { it.leftoverOf })
    }

    @Test
    fun budgetAdjustmentLowersTheBasketAndReportsThresholds() {
        val recipes = seed.recipes.filter { it.id in setOf("salmon_spinach", "rice_bowl") }
        val subset = seed.copy(recipes = recipes)
        val state = MoeatState(
            settings = baseSettings.copy(cookDays = setOf(0), appliances = allAppliances),
            recipeFeedback = mapOf("salmon_spinach" to 1, "rice_bowl" to -1),
        )
        val generous = Moeat(subset, state)
        val original = generous.planWeek(monday)
        assertEquals("salmon_spinach", original.slots.single().recipeId)
        val constrained = Moeat(subset, state.copy(settings = state.settings.copy(budgetCents = 260)))
        val adjusted = constrained.planWeek(monday)
        val total = constrained.shoppingList(adjusted).totalCents
        assertEquals("rice_bowl", adjusted.slots.single().recipeId)
        assertEquals(258, total)
        assertTrue(total < generous.shoppingList(original).totalCents)
        assertEquals(BudgetStatus.onBudget, constrained.budgetStatus(total))
        val thresholds = Moeat(seed, MoeatState(settings = Settings(budgetCents = 100)))
        assertEquals(listOf(BudgetStatus.roomToSpare, BudgetStatus.onBudget, BudgetStatus.onBudget,
            BudgetStatus.tight, BudgetStatus.tight, BudgetStatus.over),
            listOf(84, 85, 100, 101, 105, 106).map(thresholds::budgetStatus))
    }

    @Test
    fun acceptanceSwapSharedIngredientsAndPantryHaveStableQuantitiesAndCost() {
        val plan = WeekPlan(week, listOf(
            Slot(0, "dinner", "rice_bowl", 2),
            Slot(1, "dinner", "chicken_rice", 2),
        ))
        val manual = ManualItem("m1", "Obst vom Markt", 2.0, "stk", checked = true)
        val state = MoeatState(settings = baseSettings, foodMarks = stocked("carrot"),
            shopping = mapOf(week to ShoppingState(checked = setOf("rice"), manual = listOf(manual))))
        val service = Moeat(seed, state)
        val swap = service.swapCandidates(plan, "1:dinner").first { it.recipe.id == "lentil_rice" }
        assertEquals(-260, swap.differenceCents)
        val swapped = service.applySwap(plan, "1:dinner", swap.recipe.id)
        val list = service.shoppingList(swapped)
        assertEquals(list, Moeat(seed, state).shoppingList(service.applySwap(plan, "1:dinner", "lentil_rice")))
        val items = list.itemsByAisle.getValue("Vorrat").associateBy { it.ingredient.id }
        val rice = items.getValue("rice")
        val lentils = items.getValue("lentils")
        assertEquals(setOf("rice_bowl", "lentil_rice"), rice.recipeIds)
        assertEquals(550.0, rice.quantity, 0.0)
        assertEquals(2, rice.packs)
        assertEquals(318, rice.costCents)
        assertTrue(rice.checked)
        assertEquals(150.0, lentils.quantity, 0.0)
        assertEquals(1, lentils.packs)
        assertEquals(189, lentils.costCents)
        val inStock = list.alreadyHave.associateBy { it.ingredient.id }
        assertEquals(160.0, inStock.getValue("carrot").quantity, 0.0)
        assertEquals(20.0, inStock.getValue("oil").quantity, 0.0)
        assertTrue(inStock.values.all { it.costCents == 0 && it.packs == 0 })
        assertEquals(listOf(manual), list.manual)
        assertEquals(507, list.totalCents)
    }

    @Test
    fun marketComparisonRoundsPerPackAndHonorsStoreAndGlobalOverrides() {
        val plan = WeekPlan(week, listOf(Slot(0, "dinner", "rice_bowl", 1)))
        val service = Moeat(seed)
        val markets = service.compareStores(plan)
        assertEquals(listOf("lidl", "aldi_sued", "rewe"), markets.map { it.market.id })
        assertEquals(listOf(245, 258, 297), markets.map { it.totalCents })
        assertEquals(listOf(0, 13, 52), markets.map { it.differenceCents })
        assertTrue(markets.all { it.estimated })
        assertEquals(listOf("Obst & Gemüse", "Vorrat"), service.shoppingList(plan).itemsByAisle.keys.toList())
        val overrides = Moeat(seed, MoeatState(
            settings = Settings(stores = listOf("aldi_sued", "rewe")),
            shopping = mapOf(week to ShoppingState(removed = setOf("carrot"))),
            priceOverrides = mapOf("rice" to mapOf("default" to 180, "rewe" to 10)),
        ))
        assertEquals(listOf(10, 180, 180), overrides.compareStores(plan).map { it.totalCents })
        assertEquals(180, overrides.shoppingList(plan, "aldi_sued").totalCents)
        assertEquals("rewe", overrides.shoppingList(plan).storeId)
        assertEquals(10, overrides.shoppingList(plan).totalCents)
    }

    @Test
    fun unitConversionsWorkAtPackBoundaries() {
        val rice = seed.ingredients.first { it.id == "rice" }
        val egg = seed.ingredients.first { it.id == "egg" }
        assertEquals(15.0, rice.toBase(1.0, "el"), 0.0)
        assertEquals(5.0, rice.toBase(1.0, "tl"), 0.0)
        assertEquals(0.5, rice.toBase(1.0, "prise"), 0.0)
        assertEquals(30.0, rice.toBase(1.0, "bund"), 0.0)
        assertEquals(400.0, rice.toBase(1.0, "dose"), 0.0)
        assertEquals(40.0, rice.toBase(40.0, "ml"), 0.0)
        assertEquals(100.0, rice.toBase(1.0, "stk"), 0.0)
        assertEquals(2.0, egg.toBase(110.0, "g"), 0.0)
        val plan = WeekPlan(week, listOf(Slot(0, "dinner", "spinach_eggs", 3)))
        val eggs = Moeat(seed).shoppingList(plan).itemsByAisle.getValue("Milch & Eier").single()
        assertEquals(6.0, eggs.quantity, 0.0)
        assertEquals(1, eggs.packs)
    }

    @Test
    fun calorieScalingClampsAndNutritionCountsOnlyOnePerson() {
        val breakfast = seed.recipes.first { it.id == "oats_milk" }
        val dinner = seed.recipes.first { it.id == "rice_bowl" }
        val subset = seed.copy(recipes = listOf(
            breakfast.copy(nutrition = breakfast.nutrition.copy(kcal = 100.0)),
            dinner.copy(nutrition = dinner.nutrition.copy(kcal = 3000.0)),
        ))
        val settings = baseSettings.copy(cookDays = setOf(0), mealTypes = setOf("breakfast", "dinner"),
            adults = 2, kids = 1, nutritionGoal = NutritionGoal(1200))
        val service = Moeat(subset, MoeatState(settings = settings))
        val plan = service.planWeek(monday)
        assertEquals(listOf(2.0), plan.slots.map { it.portionScale })
        assertEquals(listOf(3), plan.slots.map { it.servings })
        assertEquals(200.0, service.dayNutrition(plan, 0).kcal, 0.0)
        val extra = plan.copy(extras = listOf(Extra(0, dinner.id, 3)))
        assertEquals(3200.0, service.dayNutrition(extra, 0).kcal, 0.0)
        assertEquals(3000.0, service.dayCalories(extra, 0).extrasKcal, 0.0)
        assertTrue(service.shoppingList(extra).totalCents > service.shoppingList(plan).totalCents)
        val feasible = Moeat(seed.copy(recipes = listOf(breakfast, dinner)), MoeatState(settings = settings))
        val feasiblePlan = feasible.planWeek(monday)
        assertEquals(1200.0, feasible.dayNutrition(feasiblePlan, 0).kcal, 1e-9)
        assertEquals(1200.0 * 20 / 45 / breakfast.nutrition.kcal, feasiblePlan.slots.first().portionScale, 1e-9)
    }

    @Test
    fun setupEstimateAndPantryScanUseEligibleRecipes() {
        val recipes = seed.recipes.filter { it.id in setOf("rice_bowl", "chicken_rice", "tofu_pan") }
        val subset = seed.copy(recipes = recipes)
        val service = Moeat(subset, MoeatState(foodMarks = stocked("carrot"), settings = baseSettings.copy(
            diet = Diet.VEGAN, adults = 2, cookDays = setOf(0, 1),
        )))
        val estimate = service.estimateWeek()
        assertEquals(4, estimate.servings)
        assertEquals(373, estimate.totalCents)
        assertEquals(93, estimate.centsPerServing)
        val scan = service.recipesMatchingPantry(setOf("rice"))
        assertEquals("rice_bowl", scan.getValue(PantryGroup.READY).single().recipe.id)
        assertEquals(setOf("tofu", "tomato", "onion"), scan.getValue(PantryGroup.MORE_MISSING).single().missingIngredientIds)
        val secondScan = service.recipesMatchingPantry(setOf("rice", "tofu"))
        assertEquals(setOf("tomato", "onion"), secondScan.getValue(PantryGroup.ONE_OR_TWO_MISSING).single().missingIngredientIds)
    }
}
