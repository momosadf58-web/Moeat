package de.mo.moeat

import de.mo.moeat.core.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NeedsTest {
    @Test
    fun mifflinStJeorWithActivityDeficitAndProteinPerReferenceWeight() {
        val need = Needs.of(Body(Sex.MALE, 30, 180, 95.0, 1.4, WeightGoal.LOSE))
        assertEquals(1930, need.bmr)
        assertEquals(2702, need.tdee)
        assertEquals(2200, need.kcal)
        // BMI 29.3: protein per kg of actual weight, as in the studies.
        assertEquals(95.0, need.referenceKg, 1e-9)
        assertEquals(171, need.protein)
        // BMI 34: per kg of the weight at BMI 25 (81 kg).
        val obese = Needs.of(Body(Sex.MALE, 30, 180, 110.0, 1.4, WeightGoal.LOSE))
        assertEquals(81.0, obese.referenceKg, 1e-9)
        assertEquals(146, obese.protein)
    }

    @Test
    fun losingNeverGoesBelowRestingEnergyOrTheFloor() {
        val small = Needs.of(Body(Sex.FEMALE, 60, 155, 52.0, 1.2, WeightGoal.LOSE))
        assertTrue(small.kcal >= 1200)
        assertTrue(small.kcal >= small.bmr - 25)
        val keep = Needs.of(Body(Sex.MALE, 30, 180, 75.0, 1.6, WeightGoal.KEEP))
        assertEquals(75.0 * 1.6, keep.protein.toDouble(), 1.0)
    }

    @Test
    fun proteinInGramsDecidesAndCarbsTakeTheRest() {
        val goal = NutritionGoal(2000, MacroPreset.HIGH_PROTEIN, proteinGrams = 120)
        assertEquals(MacroGrams(120, 254, 56), goal.grams)
        assertEquals(MacroSplit(24, 51, 25), goal.macros)
        assertEquals(MacroGrams(120, 245, 60), goal.copy(fatGrams = 60).grams)
        assertEquals(MacroSplit(35, 40, 25), NutritionGoal(2000, MacroPreset.HIGH_PROTEIN).macros)
    }

    @Test
    fun recipeNutritionIsTheSumOfItsIngredients() {
        val rice = Ingredient(id = "rice", name = LocalizedText("Reis"), aisle = "vorrat", baseUnit = "g",
            pack = Pack(500.0, "g"), kcal100 = 350.0, protein100 = 7.0, carbs100 = 78.0, fat100 = 0.6)
        val recipe = Recipe(id = "r", source = "test", title = LocalizedText("Reis"), servings = 2,
            mealTypes = setOf("lunch"), nutrition = Nutrition(999.0, 1.0, 1.0, 1.0),
            ingredients = listOf(RecipeIngredient("rice", 200.0, "g")))
        assertEquals(Nutrition(350.0, 7.0, 78.0, 0.6), recipe.withComputedNutrition(mapOf("rice" to rice)).nutrition)
    }

    @Test
    fun losingNeverAimsAboveTheTotalNeed() {
        val need = Needs.of(Body(Sex.MALE, 75, 160, 55.0, 1.2, WeightGoal.LOSE))
        assertTrue(need.kcal <= need.tdee + 25)
    }
}
