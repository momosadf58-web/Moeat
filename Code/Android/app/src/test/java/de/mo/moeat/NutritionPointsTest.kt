package de.mo.moeat

import de.mo.moeat.core.*
import org.junit.Assert.assertEquals
import org.junit.Test

class NutritionPointsTest {
    private fun recipe(kcal: Double, protein: Double, fat: Double) = Recipe(id = "r", source = "t", title = LocalizedText("R"),
        servings = 1, mealTypes = setOf("lunch"), ingredients = emptyList(), nutrition = Nutrition(kcal, protein, 0.0, fat))
    private val catalog = SeedCatalog(emptyList(), emptyList(), emptyList())

    @Test
    fun aHighProteinGoalPrefersLeanProteinDishes() {
        val engine = Moeat(catalog, MoeatState(settings = Settings(nutritionGoal = NutritionGoal(1800, MacroPreset.HIGH_PROTEIN))))
        assertEquals(14, engine.nutritionPoints(recipe(500.0, 50.0, 12.0)))  // 10 kcal/g protein (golden rule), lean
        assertEquals(7, engine.nutritionPoints(recipe(500.0, 42.0, 12.0)))   // 11.9 kcal/g, lean
        assertEquals(-3, engine.nutritionPoints(recipe(500.0, 20.0, 15.0)))  // 25 kcal/g
        assertEquals(-3, engine.nutritionPoints(recipe(500.0, 35.0, 30.0)))  // 14 kcal/g, 54 % fat
    }

    @Test
    fun withoutThatGoalNothingChanges() {
        val engine = Moeat(catalog, MoeatState(settings = Settings(nutritionGoal = null)))
        assertEquals(0, engine.nutritionPoints(recipe(500.0, 50.0, 12.0)))
    }
}
