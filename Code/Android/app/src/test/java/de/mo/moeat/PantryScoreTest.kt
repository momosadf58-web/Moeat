package de.mo.moeat

import de.mo.moeat.core.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PantryScoreTest {
    private fun ing(id: String, aisle: String, kcal: Double, p: Double, c: Double, f: Double, staple: Boolean = false) =
        Ingredient(id = id, name = LocalizedText(id), aisle = aisle, baseUnit = "g", pack = Pack(500.0, "g"), priceCents = 200,
            kcal100 = kcal, protein100 = p, carbs100 = c, fat100 = f, staple = staple)
    private val chicken = ing("chicken_breast", "fleisch_fisch", 105.0, 23.0, 0.0, 1.0)
    private val rice = ing("rice", "vorrat", 350.0, 7.0, 78.0, 0.6)
    private val broccoli = ing("broccoli", "obst_gemuese", 35.0, 3.5, 2.7, 0.2)
    private val curry = ing("curry_powder", "gewuerze", 325.0, 12.0, 25.0, 14.0)
    private val ingredients = listOf(chicken, rice, broccoli, curry).associateBy { it.id }
    private val curryRice = Recipe(id = "curry", source = "t", title = LocalizedText("Hähnchen-Curry mit Reis"), servings = 1,
        mealTypes = setOf("lunch", "dinner"), nutrition = Nutrition(560.0, 54.0, 64.0, 4.0),
        ingredients = listOf(RecipeIngredient("chicken_breast", 200.0, "g"), RecipeIngredient("rice", 60.0, "g"),
            RecipeIngredient("broccoli", 150.0, "g"), RecipeIngredient("curry_powder", 3.0, "g")))

    @Test
    fun rolesWeighTheProteinSourceMostAndSpicesLeast() {
        val roles = PantryScore(MoeatState(), ingredients).roles(curryRice).associate { it.first.id to it.second }
        assertEquals(Role.PROTEIN, roles["chicken_breast"])
        assertEquals(Role.CARB, roles["rice"])
        assertEquals(Role.VEG, roles["broccoli"])
        assertEquals(Role.SPICE, roles["curry_powder"])
    }

    @Test
    fun readyNeedsTheProteinAndAllNonSpicesWithFifteenPercentTolerance() {
        val state = MoeatState(foodMarks = amounts(mapOf("chicken_breast" to 175.0)) + stocked("rice", "broccoli"))
        val rating = PantryScore(state, ingredients).rate(curryRice, 1.0)
        assertEquals(0, rating.missingMain)
        assertEquals(setOf("curry_powder"), rating.missing)
        assertTrue(rating.share > 0.95)
        val short = PantryScore(MoeatState(foodMarks = amounts(mapOf("chicken_breast" to 100.0)) + stocked("rice", "broccoli")), ingredients)
            .rate(curryRice, 1.0)
        assertEquals(1, short.missingMain)
        assertFalse(short.proteinAtHome)
    }

    @Test
    fun plannedMealsUseUpTheStockDayByDay() {
        val state = MoeatState(foodMarks = amounts(mapOf("chicken_breast" to 400.0)))
        val scorer = PantryScore(state, ingredients)
        val plan = WeekPlan("2026-11-23", listOf(Slot(0, "lunch", "curry", 1), Slot(1, "lunch", "curry", 1)))
        val used = scorer.used(plan, mapOf("curry" to curryRice))
        assertEquals(400.0, used.getValue("chicken_breast"), 1e-9)
        assertEquals(0.0, scorer.coverage(curryRice.ingredients[0], 200.0, used), 1e-9)
        assertEquals(1.0, scorer.coverage(curryRice.ingredients[0], 200.0, emptyMap()), 1e-9)
    }

    @Test
    fun goldenRatioIsKcalPerGramProtein() {
        assertEquals(560.0 / 54.0, curryRice.proteinRatio!!, 1e-9)
        assertFalse(curryRice.meetsGoldenRatio)
        assertTrue(curryRice.copy(nutrition = Nutrition(500.0, 50.0, 0.0, 0.0)).meetsGoldenRatio)
    }

    /** Für Lieblingsgerichte gilt die Toleranz von 14 kcal je g Eiweiß. */
    @Test
    fun likedDishesMayUseTheToleranceUpTo14() {
        val at12 = curryRice.copy(nutrition = Nutrition(600.0, 50.0, 0.0, 0.0))
        val at15 = curryRice.copy(nutrition = Nutrition(750.0, 50.0, 0.0, 0.0))
        assertTrue(at12.meetsProteinRule(liked = true))
        assertFalse(at12.meetsProteinRule(liked = false))
        assertFalse(at15.meetsProteinRule(liked = true))
        val fav = MoeatState(cookbooks = listOf(Cookbook("favorites", "Favoriten", linkedSetOf("curry"))))
        val catalog = SeedCatalog(ingredients.values.toList(), listOf(at12), emptyList())
        assertTrue(Moeat(catalog, fav).meetsProteinRule(at12))
        assertFalse(Moeat(catalog, MoeatState()).meetsProteinRule(at12))
        assertTrue(Moeat(catalog, MoeatState()).meetsProteinRule(at12.copy(source = "Mo")))
    }
}
